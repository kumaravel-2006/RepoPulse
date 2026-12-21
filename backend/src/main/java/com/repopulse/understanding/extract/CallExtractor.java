package com.repopulse.understanding.extract;

import com.github.javaparser.Position;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ThisExpr;
import com.github.javaparser.ast.expr.VariableDeclarationExpr;
import com.github.javaparser.resolution.declarations.ResolvedMethodDeclaration;
import com.repopulse.understanding.graph.Layer;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;

import java.util.*;

public class CallExtractor {

    public record CallEvent(
            boolean isKafkaPublish,
            String callerMethodFqn,
            String callerOwnerFqn,
            String targetMethodFqn,
            String targetOwnerFqn,
            String targetMethodName,
            int targetParamCount,
            boolean targetSynthetic,
            String kafkaTopicName,
            int callOrder
    ) {}

    public record ExtractionResult(
            List<CallEvent> events,
            int totalCalls,
            int unresolvedCalls
    ) {}

    private static final Set<Layer> SCANNED_LAYERS = Set.of(
            Layer.CONTROLLER, Layer.SERVICE, Layer.COMPONENT, Layer.REPOSITORY
    );

    public ExtractionResult extract(
            ClassIndex index,
            InterfaceCollapser.CollapseResult collapseResult,
            LayerClassifier layerClassifier,
            KafkaExtractor kafkaExtractor) {

        List<CallEvent> events = new ArrayList<>();
        int totalCalls = 0;
        int unresolvedCalls = 0;

        for (ClassInfo info : index.allClasses()) {
            if (collapseResult.collapsedInterfaceFqns().contains(info.getFqn())) {
                continue;
            }
            boolean scanClass = SCANNED_LAYERS.contains(info.getLayer());

            for (ClassInfo.MethodInfo method : info.getMethods()) {
                if (!(method.astNode() instanceof MethodDeclaration md) || md.getBody().isEmpty()) {
                    continue;
                }
                if (!scanClass && !method.annotations().contains("KafkaListener")) {
                    continue;
                }

                String callerMethodFqn = info.getFqn() + "#" + method.name() + "(" + method.paramCount() + ")";
                Map<String, String> localTypes = collectLocalTypes(info, md);

                List<MethodCallExpr> calls = md.getBody().get().findAll(MethodCallExpr.class);
                calls.sort(Comparator
                        .comparingInt((MethodCallExpr c) -> c.getEnd().map(p -> p.line).orElse(Integer.MAX_VALUE))
                        .thenComparingInt(c -> c.getEnd().map(p -> p.column).orElse(Integer.MAX_VALUE)));

                int order = 0;
                for (MethodCallExpr call : calls) {
                    // Check KafkaTemplate.send / sendDefault first (Section 3.8 Pass 6)
                    Optional<String> kafkaTopic = tryExtractKafkaPublish(call, info, localTypes, kafkaExtractor);
                    if (kafkaTopic.isPresent()) {
                        order++;
                        events.add(new CallEvent(
                                true,
                                callerMethodFqn,
                                info.getFqn(),
                                null,
                                null,
                                null,
                                0,
                                false,
                                kafkaTopic.get(),
                                order
                        ));
                        continue;
                    }

                    totalCalls++;
                    Optional<ResolvedTarget> resolved = resolveCall(call, info, localTypes, index, collapseResult, layerClassifier);
                    if (resolved.isPresent()) {
                        order++;
                        ResolvedTarget target = resolved.get();
                        events.add(new CallEvent(
                                false,
                                callerMethodFqn,
                                info.getFqn(),
                                target.methodFqn(),
                                target.ownerFqn(),
                                target.methodName(),
                                target.paramCount(),
                                target.synthetic(),
                                null,
                                order
                        ));
                    } else {
                        unresolvedCalls++;
                    }
                }
            }
        }

        return new ExtractionResult(events, totalCalls, unresolvedCalls);
    }

    private Optional<String> tryExtractKafkaPublish(
            MethodCallExpr call,
            ClassInfo currentClass,
            Map<String, String> localTypes,
            KafkaExtractor kafkaExtractor) {

        String methodName = call.getNameAsString();
        if (!"send".equals(methodName) && !"sendDefault".equals(methodName)) {
            return Optional.empty();
        }
        if (call.getScope().isEmpty()) {
            return Optional.empty();
        }
        String scopeType = resolveScopeDeclaredType(call.getScope().get(), currentClass, localTypes);
        if (scopeType == null) {
            return Optional.empty();
        }
        String simple = scopeType.contains(".") ? scopeType.substring(scopeType.lastIndexOf('.') + 1) : scopeType;
        if (!"KafkaTemplate".equals(simple)) {
            return Optional.empty();
        }

        if ("sendDefault".equals(methodName)) {
            return Optional.of(kafkaExtractor.getDefaultKafkaTemplateTopic());
        }
        if (!call.getArguments().isEmpty()) {
            return Optional.of(kafkaExtractor.resolveTopicExpression(call.getArguments().get(0), currentClass));
        }
        return Optional.of("<dynamic>");
    }

    private record ResolvedTarget(
            String ownerFqn,
            String methodName,
            int paramCount,
            String methodFqn,
            boolean synthetic
    ) {}

    private Optional<ResolvedTarget> resolveCall(
            MethodCallExpr call,
            ClassInfo currentClass,
            Map<String, String> localTypes,
            ClassIndex index,
            InterfaceCollapser.CollapseResult collapseResult,
            LayerClassifier layerClassifier) {

        String methodName = call.getNameAsString();
        int argCount = call.getArguments().size();

        // 1. Try symbol solver
        try {
            ResolvedMethodDeclaration rmd = call.resolve();
            String declaringFqn = rmd.declaringType().getQualifiedName();
            String mappedOwnerFqn = collapseResult.resolveFqn(declaringFqn);
            Optional<ClassInfo> ownerOpt = index.findByFqn(mappedOwnerFqn);
            if (ownerOpt.isPresent()) {
                ClassInfo owner = ownerOpt.get();
                boolean hasMethod = owner.getMethods().stream()
                        .anyMatch(m -> m.name().equals(methodName) && m.paramCount() == argCount);
                boolean synthetic = !hasMethod && owner.getLayer() == Layer.REPOSITORY && layerClassifier.isSpringDataRepository(owner);
                if (hasMethod || synthetic) {
                    String mFqn = owner.getFqn() + "#" + methodName + "(" + argCount + ")";
                    return Optional.of(new ResolvedTarget(owner.getFqn(), methodName, argCount, mFqn, synthetic));
                }
            }
        } catch (RuntimeException ignored) {
        }

        // 2 & 3. Fallback: receiver's declared type
        if (call.getScope().isPresent() && !(call.getScope().get() instanceof ThisExpr)) {
            String scopeType = resolveScopeDeclaredType(call.getScope().get(), currentClass, localTypes);
            if (scopeType != null) {
                Optional<ClassInfo> targetClassOpt = resolveApplicationClass(scopeType, currentClass.getPackageName(), index, collapseResult);
                if (targetClassOpt.isPresent()) {
                    ClassInfo targetClass = targetClassOpt.get();
                    boolean hasMethod = targetClass.getMethods().stream()
                            .anyMatch(m -> m.name().equals(methodName) && m.paramCount() == argCount);
                    if (hasMethod) {
                        String mFqn = targetClass.getFqn() + "#" + methodName + "(" + argCount + ")";
                        return Optional.of(new ResolvedTarget(targetClass.getFqn(), methodName, argCount, mFqn, false));
                    }
                    if (targetClass.getLayer() == Layer.REPOSITORY && layerClassifier.isSpringDataRepository(targetClass)) {
                        String mFqn = targetClass.getFqn() + "#" + methodName + "(" + argCount + ")";
                        return Optional.of(new ResolvedTarget(targetClass.getFqn(), methodName, argCount, mFqn, true));
                    }
                }
            }
            return Optional.empty();
        }

        // 4. No receiver or 'this' -> method on current class
        boolean selfMethod = currentClass.getMethods().stream()
                .anyMatch(m -> m.name().equals(methodName) && m.paramCount() == argCount);
        if (selfMethod) {
            String mFqn = currentClass.getFqn() + "#" + methodName + "(" + argCount + ")";
            return Optional.of(new ResolvedTarget(currentClass.getFqn(), methodName, argCount, mFqn, false));
        }

        // 5. Unresolved
        return Optional.empty();
    }

    private String resolveScopeDeclaredType(
            Expression scope,
            ClassInfo currentClass,
            Map<String, String> localTypes) {

        if (scope instanceof NameExpr ne) {
            String name = ne.getNameAsString();
            if (localTypes.containsKey(name)) {
                return localTypes.get(name);
            }
            return currentClass.getFields().stream()
                    .filter(f -> f.name().equals(name))
                    .map(ClassInfo.FieldInfo::declaredType)
                    .findFirst()
                    .orElse(null);
        }
        if (scope instanceof FieldAccessExpr fa && fa.getScope() instanceof ThisExpr) {
            String name = fa.getNameAsString();
            return currentClass.getFields().stream()
                    .filter(f -> f.name().equals(name))
                    .map(ClassInfo.FieldInfo::declaredType)
                    .findFirst()
                    .orElse(null);
        }
        return null;
    }

    private Optional<ClassInfo> resolveApplicationClass(
            String typeName,
            String currentPackage,
            ClassIndex index,
            InterfaceCollapser.CollapseResult collapseResult) {

        String clean = typeName.trim();
        int gen = clean.indexOf('<');
        if (gen > 0) clean = clean.substring(0, gen).trim();

        Optional<ClassInfo> direct = index.findByFqn(clean);
        if (direct.isPresent()) {
            return index.findByFqn(collapseResult.resolveFqn(direct.get().getFqn()));
        }
        if (currentPackage != null && !currentPackage.isEmpty() && !clean.contains(".")) {
            Optional<ClassInfo> samePkg = index.findByFqn(currentPackage + "." + clean);
            if (samePkg.isPresent()) {
                return index.findByFqn(collapseResult.resolveFqn(samePkg.get().getFqn()));
            }
        }
        String simple = clean.contains(".") ? clean.substring(clean.lastIndexOf('.') + 1) : clean;
        return index.findUniqueBySimpleName(simple)
                .flatMap(ci -> index.findByFqn(collapseResult.resolveFqn(ci.getFqn())));
    }

    private Map<String, String> collectLocalTypes(ClassInfo currentClass, MethodDeclaration md) {
        Map<String, String> types = new HashMap<>();
        for (Parameter p : md.getParameters()) {
            types.put(p.getNameAsString(), stripGenerics(p.getType().asString()));
        }
        md.getBody().ifPresent(body -> body.findAll(VariableDeclarationExpr.class).forEach(vde -> {
            String t = stripGenerics(vde.getElementType().asString());
            if (!"var".equals(t)) {
                vde.getVariables().forEach(v -> types.put(v.getNameAsString(), t));
            }
        }));
        return types;
    }

    private String stripGenerics(String t) {
        int idx = t.indexOf('<');
        return idx > 0 ? t.substring(0, idx).trim() : t.trim();
    }
}
