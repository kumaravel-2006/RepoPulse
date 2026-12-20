package com.repopulse.understanding.extract;

import com.repopulse.understanding.graph.Layer;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class InjectionExtractor {

    public record InjectionEdge(String fromFqn, String toFqn) {}

    private static final Set<Layer> ELIGIBLE_LAYERS = Set.of(
            Layer.CONTROLLER, Layer.SERVICE, Layer.COMPONENT,
            Layer.REPOSITORY, Layer.OTHER, Layer.CONFIG
    );

    private static final Set<String> FIELD_INJECTION_ANNOTATIONS = Set.of(
            "Autowired", "Inject", "Resource"
    );

    private static final Set<String> LOMBOK_CONSTRUCTOR_ANNOTATIONS = Set.of(
            "RequiredArgsConstructor", "AllArgsConstructor"
    );

    private static final Pattern WRAPPER_PATTERN = Pattern.compile(
            "^(?:java\\.util\\.|jakarta\\.inject\\.|javax\\.inject\\.|org\\.springframework\\.beans\\.factory\\.)?" +
                    "(?:Optional|List|Set|Provider|ObjectProvider)<(.+)>$"
    );

    public List<InjectionEdge> extract(ClassIndex index, InterfaceCollapser.CollapseResult collapseResult) {
        Set<InjectionEdge> edges = new LinkedHashSet<>();

        for (ClassInfo info : index.allClasses()) {
            if (collapseResult.collapsedInterfaceFqns().contains(info.getFqn())) {
                continue;
            }
            if (!ELIGIBLE_LAYERS.contains(info.getLayer())) {
                continue;
            }

            List<String> rawDepTypes = new ArrayList<>();

            // (a) Constructor parameters
            for (ClassInfo.ConstructorInfo ctor : info.getConstructors()) {
                rawDepTypes.addAll(ctor.parameterTypes());
            }

            // (b) Non-static fields annotated @Autowired, @Inject, @Resource
            // (c) Non-static final fields when @RequiredArgsConstructor or @AllArgsConstructor is present
            boolean hasLombokCtor = info.getAnnotations().stream()
                    .anyMatch(LOMBOK_CONSTRUCTOR_ANNOTATIONS::contains);

            for (ClassInfo.FieldInfo field : info.getFields()) {
                if (field.isStatic()) {
                    continue;
                }
                boolean annotated = field.annotations().stream()
                        .anyMatch(FIELD_INJECTION_ANNOTATIONS::contains);
                if (annotated || (hasLombokCtor && field.isFinal())) {
                    rawDepTypes.add(field.declaredType());
                }
            }

            String fromFqn = collapseResult.resolveFqn(info.getFqn());

            for (String rawType : rawDepTypes) {
                resolveTargetFqn(rawType, info.getPackageName(), index, collapseResult)
                        .ifPresent(targetFqn -> {
                            if (!targetFqn.equals(fromFqn)) {
                                edges.add(new InjectionEdge(fromFqn, targetFqn));
                            }
                        });
            }
        }

        return new ArrayList<>(edges);
    }

    private Optional<String> resolveTargetFqn(
            String rawType,
            String currentPackage,
            ClassIndex index,
            InterfaceCollapser.CollapseResult collapseResult) {

        String unwrapped = unwrapType(rawType.trim());
        int genIdx = unwrapped.indexOf('<');
        if (genIdx > 0) {
            unwrapped = unwrapped.substring(0, genIdx).trim();
        }

        // Exact FQN match
        Optional<ClassInfo> direct = index.findByFqn(unwrapped);
        if (direct.isPresent()) {
            return Optional.of(collapseResult.resolveFqn(direct.get().getFqn()));
        }

        // Same-package FQN match
        if (currentPackage != null && !currentPackage.isEmpty() && !unwrapped.contains(".")) {
            Optional<ClassInfo> samePkg = index.findByFqn(currentPackage + "." + unwrapped);
            if (samePkg.isPresent()) {
                return Optional.of(collapseResult.resolveFqn(samePkg.get().getFqn()));
            }
        }

        // Unique simple name match
        String simple = unwrapped.contains(".")
                ? unwrapped.substring(unwrapped.lastIndexOf('.') + 1)
                : unwrapped;

        return index.findUniqueBySimpleName(simple)
                .map(ci -> collapseResult.resolveFqn(ci.getFqn()));
    }

    private String unwrapType(String type) {
        Matcher matcher = WRAPPER_PATTERN.matcher(type);
        if (matcher.matches()) {
            return matcher.group(1).trim();
        }
        return type;
    }
}
