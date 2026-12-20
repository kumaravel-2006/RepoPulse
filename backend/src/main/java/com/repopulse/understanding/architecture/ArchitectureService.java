package com.repopulse.understanding.architecture;

import com.repopulse.dto.AnalysisDetails;
import com.repopulse.dto.CodeSmell;
import com.repopulse.dto.HotspotAnalysis;
import com.repopulse.entity.Analysis;
import com.repopulse.entity.RiskLevel;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.AnalysisRepository;
import com.repopulse.understanding.graph.*;
import com.repopulse.understanding.job.UnderstandingJobEntity;
import com.repopulse.understanding.job.UnderstandingJobRepository;
import com.repopulse.understanding.job.UnderstandingJobStatus;
import com.repopulse.understanding.job.UnderstandingProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class ArchitectureService {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final AnalysisRepository analysisRepository;
    private final UnderstandingJobRepository jobRepository;
    private final CodeNodeRepository codeNodeRepository;
    private final CodeEdgeRepository codeEdgeRepository;
    private final UnderstandingViewRepository viewRepository;
    private final UnderstandingProperties properties;

    private final ObservationDetector observationDetector = new ObservationDetector();
    private final ArchitectureMermaidWriter mermaidWriter = new ArchitectureMermaidWriter();
    private final ArchitectureExplainer explainer = new ArchitectureExplainer();

    public ArchitectureService(
            AnalysisRepository analysisRepository,
            UnderstandingJobRepository jobRepository,
            CodeNodeRepository codeNodeRepository,
            CodeEdgeRepository codeEdgeRepository,
            UnderstandingViewRepository viewRepository,
            UnderstandingProperties properties) {
        this.analysisRepository = analysisRepository;
        this.jobRepository = jobRepository;
        this.codeNodeRepository = codeNodeRepository;
        this.codeEdgeRepository = codeEdgeRepository;
        this.viewRepository = viewRepository;
        this.properties = properties;
    }

    @Transactional
    public ArchitectureDto.ArchitectureViewResponse getArchitecture(
            Long analysisId,
            ArchitectureDto.RequestOptions options) {

        if (!analysisRepository.existsById(analysisId)) {
            throw new ResourceNotFoundException("Analysis not found: " + analysisId);
        }

        UnderstandingJobEntity job = jobRepository.findTopByAnalysisIdOrderByCreatedAtDescIdDesc(analysisId)
                .orElseThrow(() -> new UnderstandingNotReadyException("Understanding has not been generated for analysis " + analysisId));

        if (job.getStatus() != UnderstandingJobStatus.COMPLETED) {
            throw new UnderstandingNotReadyException("Understanding job is " + job.getStatus() + " for analysis " + analysisId);
        }

        String cacheKey = options.cacheKey();
        Optional<UnderstandingView> cached = viewRepository.findByAnalysisIdAndViewTypeAndViewKey(
                analysisId, "ARCHITECTURE", cacheKey);
        if (cached.isPresent()) {
            return JSON_MAPPER.readValue(cached.get().getPayload(), ArchitectureDto.ArchitectureViewResponse.class);
        }

        ArchitectureDto.ArchitectureViewResponse response = buildArchitecture(analysisId, options);

        UnderstandingView view = new UnderstandingView();
        view.setAnalysisId(analysisId);
        view.setViewType("ARCHITECTURE");
        view.setViewKey(cacheKey);
        view.setPayload(JSON_MAPPER.writeValueAsString(response));
        viewRepository.save(view);

        return response;
    }

    public ArchitectureDto.ArchitectureViewResponse buildArchitecture(
            Long analysisId,
            ArchitectureDto.RequestOptions options) {

        List<CodeNode> allNodes = codeNodeRepository.findByAnalysisId(analysisId);
        List<CodeEdge> allEdges = codeEdgeRepository.findByAnalysisId(analysisId);

        List<CodeNode> allClassNodes = allNodes.stream()
                .filter(n -> n.getKind() == NodeKind.CLASS)
                .toList();
        List<CodeNode> tableNodes = allNodes.stream()
                .filter(n -> n.getKind() == NodeKind.TABLE)
                .toList();
        List<CodeNode> topicNodes = allNodes.stream()
                .filter(n -> n.getKind() == NodeKind.KAFKA_TOPIC)
                .toList();
        int endpointCount = (int) allNodes.stream()
                .filter(n -> n.getKind() == NodeKind.ENDPOINT)
                .count();

        // Step 1: Select visible CLASS nodes
        List<CodeNode> visibleClasses = allClassNodes.stream()
                .filter(n -> isVisible(n.getLayer(), options))
                .toList();

        if (visibleClasses.isEmpty()) {
            List<ArchitectureDto.ExplanationSection> emptyExplanation = List.of(
                    new ArchitectureDto.ExplanationSection("Overview", "No application classes were found to display.")
            );
            return new ArchitectureDto.ArchitectureViewResponse(
                    analysisId,
                    options.granularity() == ArchitectureDto.Granularity.AUTO
                            ? ArchitectureDto.Granularity.CLASS
                            : options.granularity(),
                    "flowchart LR",
                    emptyExplanation,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of()
            );
        }

        // Disambiguate colliding simple names
        Map<String, Long> simpleNameCounts = allClassNodes.stream()
                .collect(Collectors.groupingBy(CodeNode::getSimpleName, Collectors.counting()));
        Map<Long, String> displayLabels = new HashMap<>();
        for (CodeNode n : allClassNodes) {
            if (simpleNameCounts.getOrDefault(n.getSimpleName(), 0L) > 1 && n.getModule() != null) {
                displayLabels.put(n.getId(), n.getSimpleName() + " (" + n.getModule() + ")");
            } else {
                displayLabels.put(n.getId(), n.getSimpleName());
            }
        }

        Map<Long, CodeNode> nodeById = allNodes.stream()
                .collect(Collectors.toMap(CodeNode::getId, n -> n));

        // Step 2: Build class-level dependencies
        Map<String, Integer> classDepWeights = new LinkedHashMap<>();
        Map<String, ObservationDetector.ClassDep> classDepPairs = new LinkedHashMap<>();

        for (CodeEdge edge : allEdges) {
            if (edge.getType() == EdgeType.INJECTS) {
                CodeNode from = nodeById.get(edge.getFromId());
                CodeNode to = nodeById.get(edge.getToId());
                if (from != null && to != null && !from.getId().equals(to.getId())) {
                    String key = from.getId() + "->" + to.getId();
                    classDepPairs.putIfAbsent(key, new ObservationDetector.ClassDep(from, to));
                    classDepWeights.putIfAbsent(key, 1);
                }
            } else if (edge.getType() == EdgeType.CALLS) {
                CodeNode fromMethod = nodeById.get(edge.getFromId());
                CodeNode toMethod = nodeById.get(edge.getToId());
                if (fromMethod != null && toMethod != null
                        && fromMethod.getOwnerId() != null && toMethod.getOwnerId() != null
                        && !fromMethod.getOwnerId().equals(toMethod.getOwnerId())) {
                    CodeNode from = nodeById.get(fromMethod.getOwnerId());
                    CodeNode to = nodeById.get(toMethod.getOwnerId());
                    if (from != null && to != null) {
                        String key = from.getId() + "->" + to.getId();
                        classDepPairs.putIfAbsent(key, new ObservationDetector.ClassDep(from, to));
                        classDepWeights.merge(key, 1, (a, b) -> a == 1 && !hasCallsKey(classDepWeights, key) ? 1 : a + b);
                    }
                }
            }
        }

        Set<Long> visibleIds = visibleClasses.stream().map(CodeNode::getId).collect(Collectors.toSet());

        // Step 7 (on class-level dependencies before aggregation)
        List<ObservationDetector.ClassDep> allClassDeps = new ArrayList<>(classDepPairs.values());
        List<ArchitectureDto.Observation> observations = observationDetector.detect(
                allClassNodes,
                allClassDeps,
                displayLabels,
                visibleIds
        );

        // Step 4: Choose granularity
        List<String> warnings = new ArrayList<>();
        ArchitectureDto.Granularity chosen = options.granularity();
        if (chosen == ArchitectureDto.Granularity.AUTO) {
            long distinctModules = visibleClasses.stream()
                    .map(CodeNode::getModule)
                    .filter(Objects::nonNull)
                    .distinct()
                    .count();
            if (visibleClasses.size() <= 40) {
                chosen = ArchitectureDto.Granularity.CLASS;
            } else if (distinctModules >= 3) {
                chosen = ArchitectureDto.Granularity.MODULE;
            } else {
                chosen = ArchitectureDto.Granularity.LAYER;
            }
        }

        List<ArchitectureDto.ArchNode> archNodes;
        List<ArchitectureDto.ArchEdge> archEdges;

        if (chosen == ArchitectureDto.Granularity.CLASS) {
            List<CodeNode> selectedClasses = visibleClasses;
            if (selectedClasses.size() > properties.getArchitecture().getMaxClassNodes()) {
                selectedClasses = selectTopByDegree(selectedClasses, allClassDeps, properties.getArchitecture().getMaxClassNodes());
                warnings.add("TRUNCATED");
            }
            Set<Long> selectedIds = selectedClasses.stream().map(CodeNode::getId).collect(Collectors.toSet());
            archEdges = buildClassEdges(selectedIds, classDepPairs, classDepWeights);

            if (options.granularity() == ArchitectureDto.Granularity.AUTO
                    && archEdges.size() > properties.getArchitecture().getMaxEdges()) {
                chosen = ArchitectureDto.Granularity.MODULE;
                warnings.add("GRANULARITY_REDUCED");
                AggregatedGraph modGraph = aggregateByModule(visibleClasses, allClassDeps, classDepWeights);
                if (modGraph.edges().size() > properties.getArchitecture().getMaxEdges()) {
                    chosen = ArchitectureDto.Granularity.LAYER;
                    AggregatedGraph layerGraph = aggregateByLayer(visibleClasses, allClassDeps, classDepWeights);
                    archNodes = layerGraph.nodes();
                    archEdges = layerGraph.edges();
                } else {
                    archNodes = modGraph.nodes();
                    archEdges = modGraph.edges();
                }
            } else {
                archNodes = buildClassNodes(selectedClasses, displayLabels, archEdges);
            }
        } else if (chosen == ArchitectureDto.Granularity.MODULE) {
            AggregatedGraph modGraph = aggregateByModule(visibleClasses, allClassDeps, classDepWeights);
            if (options.granularity() == ArchitectureDto.Granularity.AUTO
                    && modGraph.edges().size() > properties.getArchitecture().getMaxEdges()) {
                chosen = ArchitectureDto.Granularity.LAYER;
                warnings.add("GRANULARITY_REDUCED");
                AggregatedGraph layerGraph = aggregateByLayer(visibleClasses, allClassDeps, classDepWeights);
                archNodes = layerGraph.nodes();
                archEdges = layerGraph.edges();
            } else {
                archNodes = modGraph.nodes();
                archEdges = modGraph.edges();
            }
        } else {
            AggregatedGraph layerGraph = aggregateByLayer(visibleClasses, allClassDeps, classDepWeights);
            archNodes = layerGraph.nodes();
            archEdges = layerGraph.edges();
        }

        Map<Long, String> riskReasons = buildRiskReasons(analysisId, allClassNodes);
        String mermaid = mermaidWriter.write(chosen, archNodes, archEdges);
        List<ArchitectureDto.ExplanationSection> explanation = explainer.explain(
                allClassNodes,
                tableNodes,
                topicNodes,
                endpointCount,
                archNodes,
                observations,
                allClassDeps,
                riskReasons
        );

        return new ArchitectureDto.ArchitectureViewResponse(
                analysisId,
                chosen,
                mermaid,
                explanation,
                archNodes,
                archEdges,
                observations,
                warnings
        );
    }

    private boolean hasCallsKey(Map<String, Integer> weights, String key) {
        return weights.getOrDefault(key, 0) > 1;
    }

    private boolean isVisible(Layer layer, ArchitectureDto.RequestOptions options) {
        if (layer == null) {
            return options.includeUtil();
        }
        return switch (layer) {
            case CONTROLLER, SERVICE, REPOSITORY, COMPONENT -> true;
            case DTO -> options.includeDto();
            case CONFIG -> options.includeConfig();
            case ENTITY -> options.includeEntity();
            case UTIL, OTHER -> options.includeUtil();
        };
    }

    private List<CodeNode> selectTopByDegree(
            List<CodeNode> classes,
            List<ObservationDetector.ClassDep> deps,
            int limit) {

        Map<Long, Integer> degree = new HashMap<>();
        for (ObservationDetector.ClassDep dep : deps) {
            degree.merge(dep.from().getId(), 1, Integer::sum);
            degree.merge(dep.to().getId(), 1, Integer::sum);
        }

        return classes.stream()
                .sorted(Comparator
                        .comparingInt((CodeNode n) -> degree.getOrDefault(n.getId(), 0)).reversed()
                        .thenComparing(CodeNode::getSimpleName))
                .limit(limit)
                .toList();
    }

    private List<ArchitectureDto.ArchNode> buildClassNodes(
            List<CodeNode> classes,
            Map<Long, String> displayLabels,
            List<ArchitectureDto.ArchEdge> edges) {

        Map<String, Integer> fanIn = new HashMap<>();
        Map<String, Integer> fanOut = new HashMap<>();
        for (ArchitectureDto.ArchEdge e : edges) {
            fanOut.merge(e.from(), 1, Integer::sum);
            fanIn.merge(e.to(), 1, Integer::sum);
        }

        return classes.stream()
                .sorted(Comparator.comparing(CodeNode::getId))
                .map(n -> {
                    String nodeId = "n" + n.getId();
                    return new ArchitectureDto.ArchNode(
                            nodeId,
                            n.getId(),
                            "CLASS",
                            displayLabels.getOrDefault(n.getId(), n.getSimpleName()),
                            n.getLayer(),
                            n.getModule(),
                            n.getFilePath(),
                            n.getRiskLevel(),
                            n.getRiskScore() != null ? n.getRiskScore().doubleValue() : null,
                            fanIn.getOrDefault(nodeId, 0),
                            fanOut.getOrDefault(nodeId, 0)
                    );
                })
                .toList();
    }

    private List<ArchitectureDto.ArchEdge> buildClassEdges(
            Set<Long> selectedIds,
            Map<String, ObservationDetector.ClassDep> pairs,
            Map<String, Integer> weights) {

        List<ArchitectureDto.ArchEdge> result = new ArrayList<>();
        for (Map.Entry<String, ObservationDetector.ClassDep> entry : pairs.entrySet()) {
            ObservationDetector.ClassDep dep = entry.getValue();
            if (selectedIds.contains(dep.from().getId()) && selectedIds.contains(dep.to().getId())) {
                result.add(new ArchitectureDto.ArchEdge(
                        "n" + dep.from().getId(),
                        "n" + dep.to().getId(),
                        "DEPENDS",
                        weights.getOrDefault(entry.getKey(), 1)
                ));
            }
        }
        return result;
    }

    private record AggregatedGraph(List<ArchitectureDto.ArchNode> nodes, List<ArchitectureDto.ArchEdge> edges) {}

    private AggregatedGraph aggregateByModule(
            List<CodeNode> visibleClasses,
            List<ObservationDetector.ClassDep> deps,
            Map<String, Integer> weights) {

        Map<String, List<CodeNode>> byModule = visibleClasses.stream()
                .collect(Collectors.groupingBy(n -> n.getModule() != null ? n.getModule() : "core"));

        Map<Long, String> idToGroup = new HashMap<>();
        for (CodeNode n : visibleClasses) {
            idToGroup.put(n.getId(), "m_" + sanitize(n.getModule() != null ? n.getModule() : "core"));
        }

        List<ArchitectureDto.ArchEdge> edges = aggregateEdges(idToGroup, deps, weights);
        Map<String, Integer> fanIn = new HashMap<>();
        Map<String, Integer> fanOut = new HashMap<>();
        for (ArchitectureDto.ArchEdge e : edges) {
            fanOut.merge(e.from(), 1, Integer::sum);
            fanIn.merge(e.to(), 1, Integer::sum);
        }

        List<ArchitectureDto.ArchNode> nodes = byModule.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .map(entry -> {
                    String mod = entry.getKey();
                    String id = "m_" + sanitize(mod);
                    RiskInfo maxRisk = maxRisk(entry.getValue());
                    return new ArchitectureDto.ArchNode(
                            id,
                            null,
                            "MODULE",
                            mod,
                            null,
                            mod,
                            null,
                            maxRisk.level(),
                            maxRisk.score(),
                            fanIn.getOrDefault(id, 0),
                            fanOut.getOrDefault(id, 0)
                    );
                })
                .toList();

        return new AggregatedGraph(nodes, edges);
    }

    private AggregatedGraph aggregateByLayer(
            List<CodeNode> visibleClasses,
            List<ObservationDetector.ClassDep> deps,
            Map<String, Integer> weights) {

        Map<Layer, List<CodeNode>> byLayer = visibleClasses.stream()
                .collect(Collectors.groupingBy(n -> n.getLayer() != null ? n.getLayer() : Layer.OTHER));

        Map<Long, String> idToGroup = new HashMap<>();
        for (CodeNode n : visibleClasses) {
            Layer l = n.getLayer() != null ? n.getLayer() : Layer.OTHER;
            idToGroup.put(n.getId(), "l_" + l.name().toLowerCase());
        }

        List<ArchitectureDto.ArchEdge> edges = aggregateEdges(idToGroup, deps, weights);
        Map<String, Integer> fanIn = new HashMap<>();
        Map<String, Integer> fanOut = new HashMap<>();
        for (ArchitectureDto.ArchEdge e : edges) {
            fanOut.merge(e.from(), 1, Integer::sum);
            fanIn.merge(e.to(), 1, Integer::sum);
        }

        List<ArchitectureDto.ArchNode> nodes = byLayer.entrySet().stream()
                .sorted(Comparator.comparingInt(e -> e.getKey().ordinal()))
                .map(entry -> {
                    Layer layer = entry.getKey();
                    String id = "l_" + layer.name().toLowerCase();
                    RiskInfo maxRisk = maxRisk(entry.getValue());
                    return new ArchitectureDto.ArchNode(
                            id,
                            null,
                            "LAYER",
                            layer.getPluralTitle(),
                            layer,
                            null,
                            null,
                            maxRisk.level(),
                            maxRisk.score(),
                            fanIn.getOrDefault(id, 0),
                            fanOut.getOrDefault(id, 0)
                    );
                })
                .toList();

        return new AggregatedGraph(nodes, edges);
    }

    private List<ArchitectureDto.ArchEdge> aggregateEdges(
            Map<Long, String> idToGroup,
            List<ObservationDetector.ClassDep> deps,
            Map<String, Integer> weights) {

        Map<String, Integer> edgeWeights = new LinkedHashMap<>();
        for (ObservationDetector.ClassDep dep : deps) {
            String fromGroup = idToGroup.get(dep.from().getId());
            String toGroup = idToGroup.get(dep.to().getId());
            if (fromGroup != null && toGroup != null && !fromGroup.equals(toGroup)) {
                String depKey = dep.from().getId() + "->" + dep.to().getId();
                int w = weights.getOrDefault(depKey, 1);
                edgeWeights.merge(fromGroup + "|" + toGroup, w, Integer::sum);
            }
        }

        return edgeWeights.entrySet().stream()
                .map(e -> {
                    String[] parts = e.getKey().split("\\|");
                    return new ArchitectureDto.ArchEdge(parts[0], parts[1], "DEPENDS", e.getValue());
                })
                .toList();
    }

    private record RiskInfo(RiskLevel level, Double score) {}

    private RiskInfo maxRisk(List<CodeNode> nodes) {
        return nodes.stream()
                .filter(n -> n.getRiskScore() != null && n.getRiskLevel() != null)
                .max(Comparator.comparing(CodeNode::getRiskScore))
                .map(n -> new RiskInfo(n.getRiskLevel(), n.getRiskScore().doubleValue()))
                .orElse(new RiskInfo(null, null));
    }

    private String sanitize(String value) {
        return value.replaceAll("[^A-Za-z0-9_]", "_");
    }

    private Map<Long, String> buildRiskReasons(Long analysisId, List<CodeNode> classNodes) {
        Optional<Analysis> analysisOpt = analysisRepository.findById(analysisId);
        if (analysisOpt.isEmpty() || analysisOpt.get().getDetailsJson() == null) {
            return Map.of();
        }
        AnalysisDetails details;
        try {
            details = JSON_MAPPER.readValue(analysisOpt.get().getDetailsJson(), AnalysisDetails.class);
        } catch (RuntimeException ex) {
            return Map.of();
        }
        if (details == null) {
            return Map.of();
        }

        Map<String, HotspotAnalysis> hotspotByFile = new HashMap<>();
        if (details.hotspots() != null) {
            for (HotspotAnalysis h : details.hotspots()) {
                if (h.file() != null) {
                    hotspotByFile.put(h.file().replace('\\', '/'), h);
                }
            }
        }
        Map<String, Integer> smellsByClass = new HashMap<>();
        if (details.codeSmells() != null) {
            for (CodeSmell s : details.codeSmells()) {
                if (s.className() != null) {
                    smellsByClass.merge(s.className(), 1, Integer::sum);
                }
            }
        }

        Map<Long, String> reasons = new HashMap<>();
        for (CodeNode n : classNodes) {
            if (n.getRiskLevel() == null) {
                continue;
            }
            List<String> parts = new ArrayList<>();
            HotspotAnalysis hotspot = null;
            if (n.getFilePath() != null) {
                String norm = n.getFilePath().replace('\\', '/');
                for (Map.Entry<String, HotspotAnalysis> e : hotspotByFile.entrySet()) {
                    if (norm.endsWith(e.getKey()) || e.getKey().endsWith(norm)) {
                        hotspot = e.getValue();
                        break;
                    }
                }
            }
            if (hotspot != null) {
                if (hotspot.codeSmellCount() > 0) parts.add(hotspot.codeSmellCount() + " code smells");
                if (hotspot.complexity() > 0) parts.add("complexity " + hotspot.complexity());
                if (hotspot.dependencyCount() > 0) parts.add(hotspot.dependencyCount() + " dependencies");
                if (hotspot.changeCount() > 0) parts.add(hotspot.changeCount() + " git changes");
            } else {
                int smells = smellsByClass.getOrDefault(n.getSimpleName(), smellsByClass.getOrDefault(n.getFqn(), 0));
                if (smells > 0) {
                    parts.add(smells + " code smells");
                }
            }
            if (!parts.isEmpty()) {
                reasons.put(n.getId(), String.join(", ", parts));
            }
        }
        return reasons;
    }
}
