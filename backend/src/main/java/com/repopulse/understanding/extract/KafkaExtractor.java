package com.repopulse.understanding.extract;

import com.github.javaparser.ast.expr.*;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public class KafkaExtractor {

    public record KafkaConsumeEdge(
            String topicName,
            String methodFqn,
            String ownerFqn,
            String methodName,
            int paramCount
    ) {}

    private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("^\\$\\{([^:}]+)(?::([^}]*))?}$");

    private final Map<String, String> configProperties = new HashMap<>();
    private final Map<String, String> staticConstants = new HashMap<>();

    public void loadContext(Path repoRoot, ClassIndex index) {
        loadConfigFiles(repoRoot);
        loadStaticConstants(index);
    }

    public String getDefaultKafkaTemplateTopic() {
        return configProperties.getOrDefault("spring.kafka.template.default-topic", "<default topic>");
    }

    public List<KafkaConsumeEdge> extractConsumers(ClassIndex index, InterfaceCollapser.CollapseResult collapseResult) {
        List<KafkaConsumeEdge> consumers = new ArrayList<>();

        for (ClassInfo info : index.allClasses()) {
            if (collapseResult.collapsedInterfaceFqns().contains(info.getFqn())) {
                continue;
            }
            for (ClassInfo.MethodInfo method : info.getMethods()) {
                if (!method.annotations().contains("KafkaListener")) {
                    continue;
                }
                method.astNode().getAnnotationByName("KafkaListener").ifPresent(annot -> {
                    List<String> topics = extractListenerTopics(annot, info);
                    String methodFqn = info.getFqn() + "#" + method.name() + "(" + method.paramCount() + ")";
                    for (String topic : topics) {
                        consumers.add(new KafkaConsumeEdge(
                                topic, methodFqn, info.getFqn(), method.name(), method.paramCount()
                        ));
                    }
                });
            }
        }
        return consumers;
    }

    public String resolveTopicExpression(Expression expr, ClassInfo currentClass) {
        if (expr == null) {
            return "<dynamic>";
        }
        if (expr instanceof StringLiteralExpr sle) {
            return resolvePlaceholderIfAny(sle.asString());
        }
        if (expr instanceof NameExpr ne) {
            String key = currentClass.getFqn() + "." + ne.getNameAsString();
            if (staticConstants.containsKey(key)) {
                return resolvePlaceholderIfAny(staticConstants.get(key));
            }
            String bySimple = staticConstants.entrySet().stream()
                    .filter(e -> e.getKey().endsWith("." + ne.getNameAsString()))
                    .map(Map.Entry::getValue)
                    .findFirst()
                    .orElse(null);
            if (bySimple != null) {
                return resolvePlaceholderIfAny(bySimple);
            }
        }
        if (expr instanceof FieldAccessExpr fa) {
            String full = fa.toString();
            for (Map.Entry<String, String> e : staticConstants.entrySet()) {
                if (e.getKey().endsWith(full)) {
                    return resolvePlaceholderIfAny(e.getValue());
                }
            }
        }
        return "<dynamic>";
    }

    private List<String> extractListenerTopics(AnnotationExpr annot, ClassInfo currentClass) {
        List<String> topics = new ArrayList<>();
        if (annot instanceof NormalAnnotationExpr nm) {
            for (MemberValuePair pair : nm.getPairs()) {
                String name = pair.getNameAsString();
                if ("topics".equals(name) || "value".equals(name)) {
                    collectTopicExpressions(pair.getValue(), currentClass, topics);
                } else if ("topicPattern".equals(name)) {
                    String patternVal = resolveTopicExpression(pair.getValue(), currentClass);
                    topics.add("pattern:" + patternVal);
                }
            }
        } else if (annot instanceof SingleMemberAnnotationExpr sm) {
            collectTopicExpressions(sm.getMemberValue(), currentClass, topics);
        }
        return topics;
    }

    private void collectTopicExpressions(Expression expr, ClassInfo currentClass, List<String> out) {
        if (expr instanceof ArrayInitializerExpr arr) {
            for (Expression item : arr.getValues()) {
                out.add(resolveTopicExpression(item, currentClass));
            }
        } else {
            out.add(resolveTopicExpression(expr, currentClass));
        }
    }

    private String resolvePlaceholderIfAny(String raw) {
        if (raw == null) return "<dynamic>";
        Matcher m = PLACEHOLDER_PATTERN.matcher(raw.trim());
        if (!m.matches()) {
            return raw;
        }
        String key = m.group(1).trim();
        String def = m.group(2);
        if (configProperties.containsKey(key)) {
            return configProperties.get(key);
        }
        return def != null ? def : raw;
    }

    private void loadStaticConstants(ClassIndex index) {
        for (ClassInfo info : index.allClasses()) {
            if (info.getStaticStringConstants() != null) {
                info.getStaticStringConstants().forEach((name, val) ->
                        staticConstants.put(info.getFqn() + "." + name, val)
                );
            }
        }
    }

    private void loadConfigFiles(Path repoRoot) {
        try (Stream<Path> walk = Files.walk(repoRoot)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.toString().replace('\\', '/').contains("/src/main/resources/"))
                    .forEach(path -> {
                        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                        if ("application.properties".equals(name)) {
                            parseProperties(path);
                        } else if ("application.yml".equals(name) || "application.yaml".equals(name)) {
                            parseYaml(path);
                        }
                    });
        } catch (IOException ignored) {
        }
    }

    private void parseProperties(Path path) {
        try {
            Properties props = new Properties();
            props.load(Files.newBufferedReader(path, StandardCharsets.UTF_8));
            for (String key : props.stringPropertyNames()) {
                configProperties.put(key, props.getProperty(key));
            }
        } catch (IOException ignored) {
        }
    }

    private void parseYaml(Path path) {
        try {
            List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
            Deque<Map.Entry<Integer, String>> stack = new ArrayDeque<>();
            for (String rawLine : lines) {
                String line = rawLine.replaceAll("#.*$", "");
                if (line.isBlank() || !line.contains(":")) continue;
                int indent = 0;
                while (indent < line.length() && line.charAt(indent) == ' ') indent++;
                String trimmed = line.trim();
                int colon = trimmed.indexOf(':');
                String key = trimmed.substring(0, colon).trim();
                String val = trimmed.substring(colon + 1).trim();

                while (!stack.isEmpty() && stack.peek().getKey() >= indent) {
                    stack.pop();
                }
                stack.push(Map.entry(indent, key));

                if (!val.isEmpty()) {
                    if ((val.startsWith("\"") && val.endsWith("\"")) || (val.startsWith("'") && val.endsWith("'"))) {
                        val = val.substring(1, val.length() - 1);
                    }
                    List<String> parts = new ArrayList<>();
                    stack.descendingIterator().forEachRemaining(e -> parts.add(e.getValue()));
                    configProperties.put(String.join(".", parts), val);
                }
            }
        } catch (IOException ignored) {
        }
    }
}
