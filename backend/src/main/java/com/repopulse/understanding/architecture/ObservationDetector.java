package com.repopulse.understanding.architecture;

import com.repopulse.understanding.graph.CodeNode;
import com.repopulse.understanding.graph.Layer;

import java.util.*;

public class ObservationDetector {

    public record ClassDep(CodeNode from, CodeNode to) {}

    private static final Map<String, String> VIOLATION_RULES = Map.of(
            "CONTROLLER->REPOSITORY", "controller-to-repository",
            "SERVICE->CONTROLLER", "service-to-controller",
            "REPOSITORY->SERVICE", "repository-to-service",
            "REPOSITORY->CONTROLLER", "repository-to-controller",
            "COMPONENT->CONTROLLER", "component-to-controller"
    );

    public List<ArchitectureDto.Observation> detect(
            List<CodeNode> allClassNodes,
            List<ClassDep> classDeps,
            Map<Long, String> displayLabels,
            Set<Long> visibleNodeIds) {

        List<ArchitectureDto.Observation> observations = new ArrayList<>();

        // 1. Layering violations (among CONTROLLER, SERVICE, COMPONENT, REPOSITORY)
        List<ClassDep> coreDeps = classDeps.stream()
                .filter(d -> d.from().getLayer() != null && d.from().getLayer().isAlwaysVisible())
                .filter(d -> d.to().getLayer() != null && d.to().getLayer().isAlwaysVisible())
                .sorted(Comparator
                        .comparing((ClassDep d) -> label(d.from(), displayLabels))
                        .thenComparing(d -> label(d.to(), displayLabels)))
                .toList();

        for (ClassDep dep : coreDeps) {
            String key = dep.from().getLayer().name() + "->" + dep.to().getLayer().name();
            String rule = VIOLATION_RULES.get(key);
            if (rule != null) {
                observations.add(ArchitectureDto.Observation.layerViolation(
                        label(dep.from(), displayLabels),
                        label(dep.to(), displayLabels),
                        rule
                ));
            }
        }

        // 2. Circular dependencies (Tarjan's SCC on core class-level graph)
        List<List<CodeNode>> cycles = findStronglyConnectedComponents(allClassNodes, coreDeps);
        cycles.sort(Comparator.comparing(c -> label(c.get(0), displayLabels)));
        int cycleLimit = Math.min(5, cycles.size());
        for (int i = 0; i < cycleLimit; i++) {
            List<CodeNode> comp = cycles.get(i);
            boolean truncated = comp.size() > 6;
            List<String> members = comp.stream()
                    .limit(6)
                    .map(n -> label(n, displayLabels))
                    .toList();
            observations.add(ArchitectureDto.Observation.cycle(members, truncated));
        }

        // 3. Hubs (fanIn >= 2 among visible classes, top 3, ties alphabetical by simpleName)
        Map<Long, Set<Long>> incomingByTarget = new HashMap<>();
        for (ClassDep dep : classDeps) {
            if (visibleNodeIds.contains(dep.to().getId()) && !dep.from().getId().equals(dep.to().getId())) {
                incomingByTarget.computeIfAbsent(dep.to().getId(), k -> new HashSet<>()).add(dep.from().getId());
            }
        }

        Map<Long, CodeNode> byId = new HashMap<>();
        for (CodeNode n : allClassNodes) {
            byId.put(n.getId(), n);
        }

        List<Map.Entry<CodeNode, Integer>> hubs = incomingByTarget.entrySet().stream()
                .filter(e -> e.getValue().size() >= 2)
                .map(e -> Map.entry(byId.get(e.getKey()), e.getValue().size()))
                .filter(e -> e.getKey() != null)
                .sorted(Comparator
                        .comparingInt(Map.Entry<CodeNode, Integer>::getValue).reversed()
                        .thenComparing(e -> e.getKey().getSimpleName()))
                .limit(3)
                .toList();

        for (Map.Entry<CodeNode, Integer> hub : hubs) {
            observations.add(ArchitectureDto.Observation.hub(
                    label(hub.getKey(), displayLabels),
                    hub.getValue()
            ));
        }

        return observations;
    }

    private List<List<CodeNode>> findStronglyConnectedComponents(List<CodeNode> nodes, List<ClassDep> deps) {
        Map<Long, CodeNode> coreNodes = new LinkedHashMap<>();
        for (CodeNode n : nodes) {
            if (n.getLayer() != null && n.getLayer().isAlwaysVisible()) {
                coreNodes.put(n.getId(), n);
            }
        }

        Map<Long, List<Long>> adj = new HashMap<>();
        for (ClassDep dep : deps) {
            adj.computeIfAbsent(dep.from().getId(), k -> new ArrayList<>()).add(dep.to().getId());
        }

        Map<Long, Integer> indexMap = new HashMap<>();
        Map<Long, Integer> lowlink = new HashMap<>();
        Set<Long> onStack = new HashSet<>();
        Deque<Long> stack = new ArrayDeque<>();
        List<List<CodeNode>> sccs = new ArrayList<>();
        int[] indexCounter = {0};

        for (Long id : coreNodes.keySet()) {
            if (!indexMap.containsKey(id)) {
                strongConnect(id, adj, coreNodes, indexMap, lowlink, onStack, stack, sccs, indexCounter);
            }
        }
        return sccs;
    }

    private void strongConnect(
            Long v,
            Map<Long, List<Long>> adj,
            Map<Long, CodeNode> coreNodes,
            Map<Long, Integer> indexMap,
            Map<Long, Integer> lowlink,
            Set<Long> onStack,
            Deque<Long> stack,
            List<List<CodeNode>> sccs,
            int[] indexCounter) {

        indexMap.put(v, indexCounter[0]);
        lowlink.put(v, indexCounter[0]);
        indexCounter[0]++;
        stack.push(v);
        onStack.add(v);

        for (Long w : adj.getOrDefault(v, List.of())) {
            if (!coreNodes.containsKey(w)) {
                continue;
            }
            if (!indexMap.containsKey(w)) {
                strongConnect(w, adj, coreNodes, indexMap, lowlink, onStack, stack, sccs, indexCounter);
                lowlink.put(v, Math.min(lowlink.get(v), lowlink.get(w)));
            } else if (onStack.contains(w)) {
                lowlink.put(v, Math.min(lowlink.get(v), indexMap.get(w)));
            }
        }

        if (Objects.equals(lowlink.get(v), indexMap.get(v))) {
            List<CodeNode> component = new ArrayList<>();
            while (true) {
                Long w = stack.pop();
                onStack.remove(w);
                component.add(coreNodes.get(w));
                if (w.equals(v)) {
                    break;
                }
            }
            if (component.size() >= 2) {
                Collections.reverse(component);
                sccs.add(component);
            }
        }
    }

    private String label(CodeNode node, Map<Long, String> displayLabels) {
        return displayLabels.getOrDefault(node.getId(), node.getSimpleName());
    }
}
