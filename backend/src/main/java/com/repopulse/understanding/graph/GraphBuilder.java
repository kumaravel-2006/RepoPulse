package com.repopulse.understanding.graph;

import com.repopulse.entity.Analysis;
import com.repopulse.understanding.extract.InjectionExtractor;
import com.repopulse.understanding.extract.InterfaceCollapser;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class GraphBuilder {

    private final CodeNodeRepository codeNodeRepository;
    private final CodeEdgeRepository codeEdgeRepository;
    private final UnderstandingViewRepository understandingViewRepository;
    private final RiskAttacher riskAttacher = new RiskAttacher();

    public GraphBuilder(
            CodeNodeRepository codeNodeRepository,
            CodeEdgeRepository codeEdgeRepository,
            UnderstandingViewRepository understandingViewRepository) {
        this.codeNodeRepository = codeNodeRepository;
        this.codeEdgeRepository = codeEdgeRepository;
        this.understandingViewRepository = understandingViewRepository;
    }

    public record BuildStats(int classes, int endpoints, int edges) {}

    @Transactional
    public BuildStats persistGraph(
            Analysis analysis,
            ClassIndex index,
            InterfaceCollapser.CollapseResult collapseResult,
            List<InjectionExtractor.InjectionEdge> injections) {

        Long analysisId = analysis.getId();

        // Idempotent rebuild: clear existing graph & cached views
        understandingViewRepository.deleteByAnalysisId(analysisId);
        codeEdgeRepository.deleteByAnalysisId(analysisId);
        codeNodeRepository.deleteByAnalysisId(analysisId);
        codeNodeRepository.flush();

        List<CodeNode> classNodes = new ArrayList<>();
        for (ClassInfo info : index.allClasses()) {
            if (collapseResult.collapsedInterfaceFqns().contains(info.getFqn())) {
                continue;
            }
            CodeNode node = new CodeNode();
            node.setAnalysisId(analysisId);
            node.setKind(NodeKind.CLASS);
            node.setFqn(info.getFqn());
            node.setSimpleName(info.getSimpleName());
            node.setLayer(info.getLayer());
            node.setModule(info.getModule());
            node.setFilePath(info.getFilePath());
            node.setSynthetic(false);
            classNodes.add(node);
        }

        riskAttacher.attachRisk(analysis, classNodes);
        List<CodeNode> savedNodes = codeNodeRepository.saveAll(classNodes);

        Map<String, CodeNode> nodeByFqn = new HashMap<>();
        for (CodeNode saved : savedNodes) {
            nodeByFqn.put(saved.getFqn(), saved);
        }

        List<CodeEdge> edgeEntities = new ArrayList<>();
        for (InjectionExtractor.InjectionEdge inj : injections) {
            CodeNode from = nodeByFqn.get(inj.fromFqn());
            CodeNode to = nodeByFqn.get(inj.toFqn());
            if (from != null && to != null && !from.getId().equals(to.getId())) {
                CodeEdge edge = new CodeEdge();
                edge.setAnalysisId(analysisId);
                edge.setFromId(from.getId());
                edge.setToId(to.getId());
                edge.setType(EdgeType.INJECTS);
                edgeEntities.add(edge);
            }
        }

        List<CodeEdge> savedEdges = codeEdgeRepository.saveAll(edgeEntities);
        return new BuildStats(savedNodes.size(), 0, savedEdges.size());
    }
}
