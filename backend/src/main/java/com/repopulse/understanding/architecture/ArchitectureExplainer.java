package com.repopulse.understanding.architecture;

import com.repopulse.understanding.graph.CodeNode;
import com.repopulse.understanding.graph.Layer;

import java.util.*;

public class ArchitectureExplainer {

    public List<ArchitectureDto.ExplanationSection> explain(
            List<CodeNode> allClassNodes,
            List<CodeNode> tableNodes,
            List<CodeNode> topicNodes,
            int endpointCount,
            List<ArchitectureDto.ArchNode> visibleNodes,
            List<ArchitectureDto.Observation> observations) {
        return explain(allClassNodes, tableNodes, topicNodes, endpointCount, visibleNodes, observations, List.of(), Map.of());
    }

    public List<ArchitectureDto.ExplanationSection> explain(
            List<CodeNode> allClassNodes,
            List<CodeNode> tableNodes,
            List<CodeNode> topicNodes,
            int endpointCount,
            List<ArchitectureDto.ArchNode> visibleNodes,
            List<ArchitectureDto.Observation> observations,
            List<ObservationDetector.ClassDep> classDeps,
            Map<Long, String> riskReasons) {

        if (visibleNodes.isEmpty()) {
            return List.of(new ArchitectureDto.ExplanationSection(
                    "Overview",
                    "No application classes were found to display."
            ));
        }

        List<ArchitectureDto.ExplanationSection> sections = new ArrayList<>();

        long moduleCount = allClassNodes.stream()
                .map(CodeNode::getModule)
                .filter(Objects::nonNull)
                .distinct()
                .count();

        List<String> servicesDetected = allClassNodes.stream()
                .map(n -> ArchitectureMermaidWriter.extractServiceName(n.getFilePath()))
                .filter(Objects::nonNull)
                .distinct()
                .sorted()
                .toList();

        List<String> controllers = namesInLayer(allClassNodes, Layer.CONTROLLER);
        List<String> services = namesInLayer(allClassNodes, Layer.SERVICE);
        List<String> repositories = namesInLayer(allClassNodes, Layer.REPOSITORY);
        long otherCount = allClassNodes.stream()
                .filter(n -> n.getLayer() != Layer.CONTROLLER
                        && n.getLayer() != Layer.SERVICE
                        && n.getLayer() != Layer.REPOSITORY)
                .count();

        // 1. Overview
        StringBuilder overview = new StringBuilder();
        if (servicesDetected.size() >= 2) {
            overview.append(String.format(
                    "This is a multi-service (microservice) repository containing %d separate services (%s) with %d application classes across %d modules: %d controllers, %d services, %d repositories and %d other components.",
                    servicesDetected.size(), joinList(servicesDetected), allClassNodes.size(), moduleCount,
                    controllers.size(), services.size(), repositories.size(), otherCount
            ));
        } else {
            overview.append(String.format(
                    "This repository has %d application classes in %d modules: %d controllers, %d services, %d repositories and %d other components.",
                    allClassNodes.size(), moduleCount, controllers.size(), services.size(), repositories.size(), otherCount
            ));
        }
        List<String> exposesParts = new ArrayList<>();
        if (endpointCount > 0) {
            exposesParts.add(endpointCount + " HTTP endpoints");
        }
        if (!tableNodes.isEmpty()) {
            exposesParts.add(tableNodes.size() + " database tables");
        }
        if (!topicNodes.isEmpty()) {
            exposesParts.add(topicNodes.size() + " Kafka topics");
        }
        if (!exposesParts.isEmpty()) {
            overview.append(" It exposes ").append(joinList(exposesParts)).append(".");
        }
        sections.add(new ArchitectureDto.ExplanationSection("Overview", overview.toString()));

        // 2. Microservices breakdown (if >= 2 services)
        if (servicesDetected.size() >= 2) {
            List<String> serviceSummaries = new ArrayList<>();
            for (String svc : servicesDetected) {
                long count = allClassNodes.stream()
                        .filter(n -> svc.equals(ArchitectureMermaidWriter.extractServiceName(n.getFilePath())))
                        .count();
                serviceSummaries.add(svc + " (" + count + " classes)");
            }
            sections.add(new ArchitectureDto.ExplanationSection(
                    "Microservices",
                    "Detected " + servicesDetected.size() + " independent service modules: " + joinList(serviceSummaries) + ". Each service is grouped in its own box in the diagram."
            ));
        }

        // 3. Layers & Data Flow
        StringBuilder flowText = new StringBuilder();
        if (controllers.isEmpty()) {
            flowText.append("This repository has no HTTP controllers.");
        } else {
            flowText.append("Incoming requests enter through ").append(joinMaxFive(controllers)).append(".");
        }
        if (!services.isEmpty()) {
            flowText.append(" From there, calls flow into the service layer (").append(joinMaxFive(services)).append(") where business logic is executed.");
        }
        if (!repositories.isEmpty()) {
            flowText.append(" Finally, persistence and database queries are handled by ").append(joinMaxFive(repositories)).append(".");
        }
        if (!classDeps.isEmpty()) {
            long ctrlToSvc = countLayerFlow(classDeps, Layer.CONTROLLER, Layer.SERVICE);
            long svcToRepo = countLayerFlow(classDeps, Layer.SERVICE, Layer.REPOSITORY);
            long svcToSvc = countLayerFlow(classDeps, Layer.SERVICE, Layer.SERVICE);
            List<String> paths = new ArrayList<>();
            if (ctrlToSvc > 0) paths.add("Controller -> Service (" + ctrlToSvc + ")");
            if (svcToSvc > 0) paths.add("Service -> Service (" + svcToSvc + ")");
            if (svcToRepo > 0) paths.add("Service -> Repository (" + svcToRepo + ")");
            if (!paths.isEmpty()) {
                flowText.append(" Observed dependency paths: ").append(String.join(", ", paths)).append(".");
            }
        }
        sections.add(new ArchitectureDto.ExplanationSection("Layers & Data Flow", flowText.toString().trim()));

        // 4. Key classes (HUB observations)
        List<ArchitectureDto.Observation> hubs = observations.stream()
                .filter(o -> "HUB".equals(o.type()))
                .toList();
        if (!hubs.isEmpty()) {
            List<String> hubPhrases = hubs.stream()
                    .map(h -> h.name() + " (" + h.fanIn() + " dependents)")
                    .toList();
            sections.add(new ArchitectureDto.ExplanationSection(
                    "Key classes",
                    "The most depended-on classes are " + joinList(hubPhrases) + "."
            ));
        }

        // 5. Observations
        List<String> obsSentences = new ArrayList<>();
        for (ArchitectureDto.Observation obs : observations) {
            if ("LAYER_VIOLATION".equals(obs.type())) {
                obsSentences.add(obs.from() + " depends directly on " + obs.to()
                        + ", which breaks the usual controller -> service -> repository layering.");
            } else if ("CYCLE".equals(obs.type()) && obs.members() != null && !obs.members().isEmpty()) {
                List<String> cyclePath = new ArrayList<>(obs.members());
                cyclePath.add(obs.members().get(0));
                obsSentences.add("Circular dependency: " + String.join(" -> ", cyclePath) + ".");
            }
        }
        if (obsSentences.isEmpty()) {
            obsSentences.add("No layering violations or circular dependencies were detected.");
        }
        sections.add(new ArchitectureDto.ExplanationSection("Observations", String.join(" ", obsSentences)));

        // 6. Risk (only if risk data exists, with reasons!)
        List<CodeNode> riskyClasses = allClassNodes.stream()
                .filter(n -> n.getRiskScore() != null && n.getRiskLevel() != null)
                .sorted(Comparator
                        .comparing(CodeNode::getRiskScore).reversed()
                        .thenComparing(CodeNode::getSimpleName))
                .limit(3)
                .toList();
        if (!riskyClasses.isEmpty()) {
            List<String> riskPhrases = riskyClasses.stream()
                    .map(n -> {
                        String reason = riskReasons.get(n.getId());
                        return reason != null && !reason.isBlank()
                                ? n.getSimpleName() + " (" + n.getRiskLevel().name() + " — " + reason + ")"
                                : n.getSimpleName() + " (" + n.getRiskLevel().name() + ")";
                    })
                    .toList();
            sections.add(new ArchitectureDto.ExplanationSection(
                    "Risk",
                    "The highest-risk classes in this architecture are " + joinList(riskPhrases) + "."
            ));
        }

        // 7. Caveat (always last)
        sections.add(new ArchitectureDto.ExplanationSection(
                "Caveat",
                "This diagram is inferred from static analysis of the source code (classes, annotations, and constructor/field injections). Runtime wiring such as reflection, conditional beans, HTTP/Feign calls between microservices, and XML configuration is not captured."
        ));

        return sections;
    }

    private long countLayerFlow(List<ObservationDetector.ClassDep> deps, Layer fromLayer, Layer toLayer) {
        return deps.stream()
                .filter(d -> d.from().getLayer() == fromLayer && d.to().getLayer() == toLayer)
                .count();
    }

    private List<String> namesInLayer(List<CodeNode> nodes, Layer layer) {
        return nodes.stream()
                .filter(n -> n.getLayer() == layer)
                .map(CodeNode::getSimpleName)
                .sorted()
                .toList();
    }

    private String joinMaxFive(List<String> items) {
        if (items.size() <= 5) {
            return joinList(items);
        }
        List<String> firstFive = items.subList(0, 5);
        int remaining = items.size() - 5;
        return String.join(", ", firstFive) + " and " + remaining + " more";
    }

    private String joinList(List<String> items) {
        if (items.isEmpty()) {
            return "";
        }
        if (items.size() == 1) {
            return items.get(0);
        }
        if (items.size() == 2) {
            return items.get(0) + " and " + items.get(1);
        }
        return String.join(", ", items.subList(0, items.size() - 1)) + " and " + items.get(items.size() - 1);
    }
}
