package com.repopulse.understanding.flow;

import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.AnalysisRepository;
import com.repopulse.understanding.architecture.ArchitectureDto;
import com.repopulse.understanding.architecture.UnderstandingNotReadyException;
import com.repopulse.understanding.graph.*;
import com.repopulse.understanding.job.UnderstandingJobEntity;
import com.repopulse.understanding.job.UnderstandingJobRepository;
import com.repopulse.understanding.job.UnderstandingJobStatus;
import com.repopulse.understanding.job.UnderstandingProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;
import java.util.stream.Collectors;

@Service
public class FlowService {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    private final AnalysisRepository analysisRepository;
    private final UnderstandingJobRepository jobRepository;
    private final CodeNodeRepository codeNodeRepository;
    private final CodeEdgeRepository codeEdgeRepository;
    private final UnderstandingViewRepository viewRepository;
    private final UnderstandingProperties properties;

    private final FlowWalker flowWalker = new FlowWalker();
    private final SequenceMermaidWriter mermaidWriter = new SequenceMermaidWriter();
    private final FlowExplainer explainer = new FlowExplainer();

    public FlowService(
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

    public FlowDto.EndpointsResponse listEndpoints(Long analysisId) {
        UnderstandingJobEntity job = requireCompletedJob(analysisId);

        List<CodeNode> allNodes = codeNodeRepository.findByAnalysisId(analysisId);
        List<CodeEdge> allEdges = codeEdgeRepository.findByAnalysisId(analysisId);

        Map<Long, CodeNode> nodeById = allNodes.stream().collect(Collectors.toMap(CodeNode::getId, n -> n));
        Map<Long, CodeNode> handlerByEndpointId = new HashMap<>();
        for (CodeEdge e : allEdges) {
            if (e.getType() == EdgeType.EXPOSES) {
                CodeNode handler = nodeById.get(e.getToId());
                if (handler != null) {
                    handlerByEndpointId.put(e.getFromId(), handler);
                }
            }
        }

        List<FlowDto.EndpointSummary> endpoints = allNodes.stream()
                .filter(n -> n.getKind() == NodeKind.ENDPOINT)
                .map(ep -> {
                    CodeNode owner = ep.getOwnerId() != null ? nodeById.get(ep.getOwnerId()) : null;
                    CodeNode handler = handlerByEndpointId.get(ep.getId());
                    String handlerName = (owner != null && handler != null)
                            ? owner.getSimpleName() + "#" + handler.getSimpleName()
                            : ep.getSimpleName();
                    return new FlowDto.EndpointSummary(
                            ep.getId(),
                            ep.getHttpMethod(),
                            ep.getHttpPath(),
                            handlerName,
                            owner != null ? owner.getRiskLevel() : null
                    );
                })
                .sorted(Comparator
                        .comparing((FlowDto.EndpointSummary e) -> e.path() != null ? e.path().toLowerCase(Locale.ROOT) : "")
                        .thenComparing(e -> e.httpMethod() != null ? e.httpMethod().toLowerCase(Locale.ROOT) : ""))
                .toList();

        String message = endpoints.isEmpty() ? "No HTTP entry points were detected in this repository." : null;
        return new FlowDto.EndpointsResponse(endpoints, message);
    }

    @Transactional
    public FlowDto.FlowViewResponse getFlow(
            Long analysisId,
            Long endpointId,
            Integer maxDepthParam,
            boolean includeUtil,
            boolean includeAsync) {

        UnderstandingJobEntity job = requireCompletedJob(analysisId);

        int maxDepth = maxDepthParam != null ? maxDepthParam : properties.getFlow().getDefaultDepth();
        maxDepth = Math.max(1, Math.min(properties.getFlow().getMaxDepth(), maxDepth));

        String cacheKey = endpointId + "|" + maxDepth + "|" + includeUtil + "|" + includeAsync;
        Optional<UnderstandingView> cached = viewRepository.findByAnalysisIdAndViewTypeAndViewKey(
                analysisId, "FLOW", cacheKey);
        if (cached.isPresent()) {
            return JSON_MAPPER.readValue(cached.get().getPayload(), FlowDto.FlowViewResponse.class);
        }

        List<CodeNode> allNodes = codeNodeRepository.findByAnalysisId(analysisId);
        List<CodeEdge> allEdges = codeEdgeRepository.findByAnalysisId(analysisId);

        CodeNode endpointNode = allNodes.stream()
                .filter(n -> n.getId().equals(endpointId) && n.getKind() == NodeKind.ENDPOINT)
                .findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Endpoint not found: " + endpointId));

        Map<Long, CodeNode> nodeById = allNodes.stream().collect(Collectors.toMap(CodeNode::getId, n -> n));
        CodeNode owner = endpointNode.getOwnerId() != null ? nodeById.get(endpointNode.getOwnerId()) : null;
        CodeNode handler = allEdges.stream()
                .filter(e -> e.getType() == EdgeType.EXPOSES && e.getFromId().equals(endpointId))
                .map(e -> nodeById.get(e.getToId()))
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(null);

        String handlerName = (owner != null && handler != null)
                ? owner.getSimpleName() + "#" + handler.getSimpleName()
                : endpointNode.getSimpleName();
        FlowDto.EndpointSummary endpointSummary = new FlowDto.EndpointSummary(
                endpointNode.getId(),
                endpointNode.getHttpMethod(),
                endpointNode.getHttpPath(),
                handlerName,
                owner != null ? owner.getRiskLevel() : null
        );

        FlowWalker.WalkResult walkResult = flowWalker.walk(
                endpointNode,
                allNodes,
                allEdges,
                new FlowWalker.WalkOptions(maxDepth, includeUtil, includeAsync, properties.getFlow().getMaxSteps())
        );

        List<String> combinedWarnings = new ArrayList<>(parseWarnings(job.getWarnings()));
        for (String w : walkResult.warnings()) {
            if (!combinedWarnings.contains(w)) {
                combinedWarnings.add(w);
            }
        }

        String mermaid = mermaidWriter.write(walkResult.steps());
        List<ArchitectureDto.ExplanationSection> explanation = explainer.explain(
                endpointSummary,
                walkResult.steps(),
                combinedWarnings
        );

        FlowDto.FlowViewResponse response = new FlowDto.FlowViewResponse(
                analysisId,
                endpointSummary,
                mermaid,
                walkResult.steps(),
                explanation,
                combinedWarnings
        );

        UnderstandingView view = new UnderstandingView();
        view.setAnalysisId(analysisId);
        view.setViewType("FLOW");
        view.setViewKey(cacheKey);
        view.setPayload(JSON_MAPPER.writeValueAsString(response));
        viewRepository.save(view);

        return response;
    }

    private UnderstandingJobEntity requireCompletedJob(Long analysisId) {
        if (!analysisRepository.existsById(analysisId)) {
            throw new ResourceNotFoundException("Analysis not found: " + analysisId);
        }
        UnderstandingJobEntity job = jobRepository.findTopByAnalysisIdOrderByCreatedAtDescIdDesc(analysisId)
                .orElseThrow(() -> new UnderstandingNotReadyException("Understanding has not been generated for analysis " + analysisId));
        if (job.getStatus() != UnderstandingJobStatus.COMPLETED) {
            throw new UnderstandingNotReadyException("Understanding job is " + job.getStatus() + " for analysis " + analysisId);
        }
        return job;
    }

    private List<String> parseWarnings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return JSON_MAPPER.readValue(json, new TypeReference<>() {});
        } catch (RuntimeException ex) {
            return List.of();
        }
    }
}
