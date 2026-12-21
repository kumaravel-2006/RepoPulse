package com.repopulse.understanding.flow;

import com.repopulse.understanding.graph.CodeEdge;
import com.repopulse.understanding.graph.CodeNode;
import com.repopulse.understanding.graph.EdgeType;
import com.repopulse.understanding.graph.Layer;
import com.repopulse.understanding.graph.NodeKind;

import java.util.*;

public class FlowWalker {

    public record WalkOptions(
            int maxDepth,
            boolean includeUtil,
            boolean includeAsync,
            int maxSteps
    ) {}

    public record WalkResult(
            List<FlowDto.FlowStep> steps,
            List<String> warnings
    ) {}

    public WalkResult walk(
            CodeNode endpointNode,
            List<CodeNode> allNodes,
            List<CodeEdge> allEdges,
            WalkOptions options) {

        Map<Long, CodeNode> nodeById = new HashMap<>();
        for (CodeNode n : allNodes) {
            nodeById.put(n.getId(), n);
        }

        // Index edges by fromId
        Map<Long, List<CodeEdge>> outgoingByMethod = new HashMap<>();
        Map<Long, List<CodeEdge>> readWriteByMethod = new HashMap<>();
        Map<Long, List<CodeEdge>> consumesByTopic = new HashMap<>();
        CodeNode handlerMethod = null;

        for (CodeEdge e : allEdges) {
            if (e.getType() == EdgeType.EXPOSES && e.getFromId().equals(endpointNode.getId())) {
                handlerMethod = nodeById.get(e.getToId());
            } else if (e.getType() == EdgeType.CALLS || e.getType() == EdgeType.PUBLISHES) {
                outgoingByMethod.computeIfAbsent(e.getFromId(), k -> new ArrayList<>()).add(e);
            } else if (e.getType() == EdgeType.READS_WRITES) {
                readWriteByMethod.computeIfAbsent(e.getFromId(), k -> new ArrayList<>()).add(e);
            } else if (e.getType() == EdgeType.CONSUMES) {
                consumesByTopic.computeIfAbsent(e.getFromId(), k -> new ArrayList<>()).add(e);
            }
        }

        for (List<CodeEdge> list : outgoingByMethod.values()) {
            list.sort(Comparator.comparingInt(e -> e.getCallOrder() != null ? e.getCallOrder() : Integer.MAX_VALUE));
        }

        if (handlerMethod == null) {
            return new WalkResult(List.of(), List.of());
        }

        CodeNode controllerClass = nodeById.get(handlerMethod.getOwnerId());
        if (controllerClass == null) {
            return new WalkResult(List.of(), List.of());
        }

        List<FlowDto.FlowStep> steps = new ArrayList<>();
        Set<String> warnings = new LinkedHashSet<>();

        String verb = endpointNode.getHttpMethod() != null ? endpointNode.getHttpMethod() : "ANY";
        String pathLabel = verb + " " + endpointNode.getHttpPath();
        steps.add(new FlowDto.FlowStep(
                1,
                FlowDto.StepType.ENTRY,
                "Client",
                controllerClass.getSimpleName(),
                pathLabel,
                1,
                false,
                controllerClass.getLayer(),
                controllerClass.getRiskLevel(),
                controllerClass.getFilePath(),
                null,
                null,
                null,
                null
        ));

        Set<Long> activePath = new HashSet<>();
        activePath.add(handlerMethod.getId());

        WalkContext ctx = new WalkContext(
                nodeById, outgoingByMethod, readWriteByMethod, consumesByTopic,
                options, steps, warnings
        );

        walkMethod(ctx, handlerMethod, 1, controllerClass.getSimpleName(), false, 0, activePath);

        // Re-index 1..N
        List<FlowDto.FlowStep> indexed = new ArrayList<>(steps.size());
        for (int i = 0; i < steps.size(); i++) {
            FlowDto.FlowStep s = steps.get(i);
            indexed.add(new FlowDto.FlowStep(
                    i + 1, s.type(), s.from(), s.to(), s.label(), s.depth(), s.async(),
                    s.layer(), s.riskLevel(), s.filePath(), s.tableName(), s.topicName(),
                    s.polymorphic(), s.implementationCount()
            ));
        }

        return new WalkResult(indexed, new ArrayList<>(warnings));
    }

    private static class WalkContext {
        final Map<Long, CodeNode> nodeById;
        final Map<Long, List<CodeEdge>> outgoingByMethod;
        final Map<Long, List<CodeEdge>> readWriteByMethod;
        final Map<Long, List<CodeEdge>> consumesByTopic;
        final WalkOptions options;
        final List<FlowDto.FlowStep> steps;
        final Set<String> warnings;
        boolean truncated = false;

        WalkContext(
                Map<Long, CodeNode> nodeById,
                Map<Long, List<CodeEdge>> outgoingByMethod,
                Map<Long, List<CodeEdge>> readWriteByMethod,
                Map<Long, List<CodeEdge>> consumesByTopic,
                WalkOptions options,
                List<FlowDto.FlowStep> steps,
                Set<String> warnings) {
            this.nodeById = nodeById;
            this.outgoingByMethod = outgoingByMethod;
            this.readWriteByMethod = readWriteByMethod;
            this.consumesByTopic = consumesByTopic;
            this.options = options;
            this.steps = steps;
            this.warnings = warnings;
        }

        boolean canAddStep() {
            if (truncated) {
                return false;
            }
            if (steps.size() >= options.maxSteps()) {
                truncated = true;
                warnings.add("TRUNCATED");
                String lastParticipant = steps.isEmpty() ? "Client" : steps.get(steps.size() - 1).to();
                steps.add(new FlowDto.FlowStep(
                        steps.size() + 1,
                        FlowDto.StepType.NOTE,
                        lastParticipant,
                        lastParticipant,
                        "Flow truncated after " + options.maxSteps() + " steps",
                        1,
                        false,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null
                ));
                return false;
            }
            return true;
        }
    }

    private void walkMethod(
            WalkContext ctx,
            CodeNode method,
            int depth,
            String callerParticipant,
            boolean async,
            int asyncHops,
            Set<Long> path) {

        if (ctx.truncated) {
            return;
        }

        CodeNode owner = ctx.nodeById.get(method.getOwnerId());
        if (owner == null) {
            return;
        }

        List<CodeEdge> events = ctx.outgoingByMethod.getOrDefault(method.getId(), List.of());
        if (depth >= ctx.options.maxDepth()) {
            if (!events.isEmpty() && ctx.canAddStep()) {
                ctx.steps.add(noteStep(callerParticipant, "Deeper calls omitted", depth, async));
            }
            return;
        }

        for (CodeEdge edge : events) {
            if (ctx.truncated) {
                return;
            }

            if (edge.getType() == EdgeType.CALLS) {
                CodeNode target = ctx.nodeById.get(edge.getToId());
                if (target == null) continue;
                CodeNode targetOwner = ctx.nodeById.get(target.getOwnerId());
                if (targetOwner == null) continue;

                if (path.contains(target.getId())) {
                    if (ctx.canAddStep()) {
                        ctx.steps.add(noteStep(
                                callerParticipant,
                                "Recursion: " + targetOwner.getSimpleName() + "." + target.getSimpleName() + "() is called again here.",
                                depth,
                                async
                        ));
                    }
                    continue;
                }

                // Rule 3: Same-class calls draw no arrow, traverse with participant unchanged
                if (targetOwner.getId().equals(owner.getId())) {
                    path.add(target.getId());
                    walkMethod(ctx, target, depth + 1, callerParticipant, async, asyncHops, path);
                    path.remove(target.getId());
                    continue;
                }

                // Rule 5: Hidden classes (e.g. UTIL/OTHER when includeUtil=false)
                if (!isVisible(targetOwner.getLayer(), ctx.options.includeUtil())) {
                    path.add(target.getId());
                    walkMethod(ctx, target, depth + 1, callerParticipant, async, asyncHops, path);
                    path.remove(target.getId());
                    continue;
                }

                if (!ctx.canAddStep()) {
                    return;
                }
                ctx.steps.add(new FlowDto.FlowStep(
                        ctx.steps.size() + 1,
                        FlowDto.StepType.SYNC_CALL,
                        callerParticipant,
                        targetOwner.getSimpleName(),
                        target.getSimpleName() + "()",
                        depth + 1,
                        async,
                        targetOwner.getLayer(),
                        targetOwner.getRiskLevel(),
                        targetOwner.getFilePath(),
                        null,
                        null,
                        null,
                        null
                ));

                // Rule 4: Repository calls -> emit DB step from READS_WRITES
                if (targetOwner.getLayer() == Layer.REPOSITORY) {
                    emitRepositoryDbSteps(ctx, target, targetOwner, depth + 1, async);
                }

                path.add(target.getId());
                walkMethod(ctx, target, depth + 1, targetOwner.getSimpleName(), async, asyncHops, path);
                path.remove(target.getId());

            } else if (edge.getType() == EdgeType.PUBLISHES) {
                CodeNode topic = ctx.nodeById.get(edge.getToId());
                if (topic == null) continue;

                if (!ctx.canAddStep()) {
                    return;
                }
                String topicName = topic.getExternalRef() != null ? topic.getExternalRef() : topic.getSimpleName();
                ctx.steps.add(new FlowDto.FlowStep(
                        ctx.steps.size() + 1,
                        FlowDto.StepType.PUBLISH,
                        callerParticipant,
                        "Kafka",
                        "publish " + topicName,
                        depth,
                        async,
                        null,
                        null,
                        null,
                        null,
                        topicName,
                        null,
                        null
                ));

                if (ctx.options.includeAsync()) {
                    followAsyncConsumers(ctx, topic, topicName, asyncHops);
                }
            }
        }
    }

    private void emitRepositoryDbSteps(
            WalkContext ctx,
            CodeNode repoMethod,
            CodeNode repoOwner,
            int depth,
            boolean async) {

        List<CodeEdge> rwEdges = ctx.readWriteByMethod.getOrDefault(repoMethod.getId(), List.of());
        for (CodeEdge rw : rwEdges) {
            CodeNode table = ctx.nodeById.get(rw.getToId());
            if (table == null || table.getKind() != NodeKind.TABLE) continue;
            if (!ctx.canAddStep()) return;

            String tableName = table.getExternalRef() != null ? table.getExternalRef() : table.getSimpleName();
            String label = rw.getLabel() != null ? rw.getLabel() : "UNKNOWN";
            FlowDto.StepType stepType;
            String arrowLabel;
            switch (label) {
                case "READ" -> {
                    stepType = FlowDto.StepType.DB_READ;
                    arrowLabel = "SELECT " + tableName;
                }
                case "WRITE" -> {
                    stepType = FlowDto.StepType.DB_WRITE;
                    arrowLabel = "WRITE " + tableName;
                }
                default -> {
                    stepType = FlowDto.StepType.DB_ACCESS;
                    arrowLabel = "ACCESS " + tableName;
                }
            }

            ctx.steps.add(new FlowDto.FlowStep(
                    ctx.steps.size() + 1,
                    stepType,
                    repoOwner.getSimpleName(),
                    "Database",
                    arrowLabel,
                    depth,
                    async,
                    null,
                    null,
                    null,
                    tableName,
                    null,
                    null,
                    null
            ));
        }
    }

    private void followAsyncConsumers(WalkContext ctx, CodeNode topic, String topicName, int asyncHops) {
        List<CodeEdge> consumeEdges = ctx.consumesByTopic.getOrDefault(topic.getId(), List.of());
        if (consumeEdges.isEmpty()) {
            return;
        }
        if (asyncHops >= 2) {
            if (ctx.canAddStep()) {
                ctx.steps.add(noteStep("Kafka", "Further asynchronous processing omitted", 1, true));
            }
            return;
        }

        List<CodeNode> consumerMethods = consumeEdges.stream()
                .map(e -> ctx.nodeById.get(e.getToId()))
                .filter(Objects::nonNull)
                .filter(m -> ctx.nodeById.get(m.getOwnerId()) != null)
                .sorted(Comparator.comparing(m -> ctx.nodeById.get(m.getOwnerId()).getSimpleName()))
                .toList();

        for (CodeNode consumerMethod : consumerMethods) {
            if (ctx.truncated) return;
            CodeNode consumerClass = ctx.nodeById.get(consumerMethod.getOwnerId());
            if (consumerClass == null) continue;

            if (!ctx.canAddStep()) return;
            ctx.steps.add(new FlowDto.FlowStep(
                    ctx.steps.size() + 1,
                    FlowDto.StepType.CONSUME,
                    "Kafka",
                    consumerClass.getSimpleName(),
                    consumerMethod.getSimpleName() + "()",
                    1,
                    true,
                    consumerClass.getLayer(),
                    consumerClass.getRiskLevel(),
                    consumerClass.getFilePath(),
                    null,
                    topicName,
                    null,
                    null
            ));

            Set<Long> freshPath = new HashSet<>();
            freshPath.add(consumerMethod.getId());
            walkMethod(ctx, consumerMethod, 1, consumerClass.getSimpleName(), true, asyncHops + 1, freshPath);
        }
    }

    private FlowDto.FlowStep noteStep(String participant, String text, int depth, boolean async) {
        return new FlowDto.FlowStep(
                0,
                FlowDto.StepType.NOTE,
                participant,
                participant,
                text,
                depth,
                async,
                null,
                null,
                null,
                null,
                null,
                null,
                null
        );
    }

    private boolean isVisible(Layer layer, boolean includeUtil) {
        if (layer == null) return includeUtil;
        return layer.isAlwaysVisible() || includeUtil;
    }
}
