package com.repopulse.understanding.graph;

import com.repopulse.entity.Analysis;
import com.repopulse.understanding.extract.*;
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
        return persistGraph(analysis, index, collapseResult, injections,
                List.of(), List.of(), List.of(), Map.of());
    }

    @Transactional
    public BuildStats persistGraph(
            Analysis analysis,
            ClassIndex index,
            InterfaceCollapser.CollapseResult collapseResult,
            List<InjectionExtractor.InjectionEdge> injections,
            List<EndpointExtractor.ExtractedEndpoint> endpoints,
            List<CallExtractor.CallEvent> callEvents,
            List<KafkaExtractor.KafkaConsumeEdge> kafkaConsumers,
            Map<String, String> repoToTable) {

        Long analysisId = analysis.getId();

        // Idempotent rebuild: clear existing graph & cached views
        understandingViewRepository.deleteByAnalysisId(analysisId);
        codeEdgeRepository.deleteByAnalysisId(analysisId);
        codeNodeRepository.deleteByAnalysisId(analysisId);
        codeNodeRepository.flush();

        // 1. Persist CLASS nodes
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
        List<CodeNode> savedClassNodes = codeNodeRepository.saveAll(classNodes);

        Map<String, CodeNode> classByFqn = new HashMap<>();
        for (CodeNode saved : savedClassNodes) {
            classByFqn.put(saved.getFqn(), saved);
        }

        // 2. Collect METHOD, ENDPOINT, KAFKA_TOPIC, and TABLE nodes
        Map<String, CodeNode> methodNodesByFqn = new LinkedHashMap<>();
        Map<String, CodeNode> endpointNodesByFqn = new LinkedHashMap<>();
        Map<String, CodeNode> topicNodesByName = new LinkedHashMap<>();
        Map<String, CodeNode> tableNodesByName = new LinkedHashMap<>();

        for (EndpointExtractor.ExtractedEndpoint ep : endpoints) {
            CodeNode owner = classByFqn.get(ep.ownerFqn());
            if (owner == null) continue;
            ensureMethodNode(analysisId, ep.methodFqn(), ep.methodName(), owner, false, methodNodesByFqn);

            endpointNodesByFqn.computeIfAbsent(ep.endpointFqn(), k -> {
                CodeNode en = new CodeNode();
                en.setAnalysisId(analysisId);
                en.setKind(NodeKind.ENDPOINT);
                en.setFqn(ep.endpointFqn());
                en.setSimpleName(ep.httpMethod() + " " + ep.httpPath());
                en.setHttpMethod(ep.httpMethod());
                en.setHttpPath(ep.httpPath());
                en.setOwnerId(owner.getId());
                en.setSynthetic(false);
                return en;
            });
        }

        for (CallExtractor.CallEvent ev : callEvents) {
            CodeNode callerOwner = classByFqn.get(ev.callerOwnerFqn());
            if (callerOwner != null) {
                String callerSimple = extractMethodSimpleName(ev.callerMethodFqn());
                ensureMethodNode(analysisId, ev.callerMethodFqn(), callerSimple, callerOwner, false, methodNodesByFqn);
            }
            if (ev.isKafkaPublish()) {
                ensureTopicNode(analysisId, ev.kafkaTopicName(), topicNodesByName);
            } else {
                CodeNode targetOwner = classByFqn.get(ev.targetOwnerFqn());
                if (targetOwner != null) {
                    ensureMethodNode(analysisId, ev.targetMethodFqn(), ev.targetMethodName(), targetOwner, ev.targetSynthetic(), methodNodesByFqn);
                }
            }
        }

        for (KafkaExtractor.KafkaConsumeEdge cons : kafkaConsumers) {
            CodeNode owner = classByFqn.get(cons.ownerFqn());
            if (owner == null) continue;
            ensureMethodNode(analysisId, cons.methodFqn(), cons.methodName(), owner, false, methodNodesByFqn);
            ensureTopicNode(analysisId, cons.topicName(), topicNodesByName);
        }

        for (String tableName : repoToTable.values()) {
            tableNodesByName.computeIfAbsent(tableName, t -> {
                CodeNode tn = new CodeNode();
                tn.setAnalysisId(analysisId);
                tn.setKind(NodeKind.TABLE);
                tn.setFqn(t);
                tn.setSimpleName(t);
                tn.setExternalRef(t);
                tn.setSynthetic(false);
                return tn;
            });
        }

        List<CodeNode> extraNodes = new ArrayList<>();
        extraNodes.addAll(methodNodesByFqn.values());
        extraNodes.addAll(endpointNodesByFqn.values());
        extraNodes.addAll(topicNodesByName.values());
        extraNodes.addAll(tableNodesByName.values());
        List<CodeNode> savedExtraNodes = codeNodeRepository.saveAll(extraNodes);

        Map<String, CodeNode> savedMethods = new HashMap<>();
        Map<String, CodeNode> savedEndpoints = new HashMap<>();
        Map<String, CodeNode> savedTopics = new HashMap<>();
        Map<String, CodeNode> savedTables = new HashMap<>();

        for (CodeNode n : savedExtraNodes) {
            switch (n.getKind()) {
                case METHOD -> savedMethods.put(n.getFqn(), n);
                case ENDPOINT -> savedEndpoints.put(n.getFqn(), n);
                case KAFKA_TOPIC -> savedTopics.put(n.getFqn(), n);
                case TABLE -> savedTables.put(n.getFqn(), n);
                default -> { }
            }
        }

        // 3. Build all edges
        List<CodeEdge> edgeEntities = new ArrayList<>();
        Set<String> dedupEdges = new HashSet<>();

        // INJECTS
        for (InjectionExtractor.InjectionEdge inj : injections) {
            CodeNode from = classByFqn.get(inj.fromFqn());
            CodeNode to = classByFqn.get(inj.toFqn());
            if (from != null && to != null && !from.getId().equals(to.getId())) {
                addEdge(analysisId, from.getId(), to.getId(), EdgeType.INJECTS, null, null, edgeEntities, dedupEdges);
            }
        }

        // EXPOSES
        for (EndpointExtractor.ExtractedEndpoint ep : endpoints) {
            CodeNode from = savedEndpoints.get(ep.endpointFqn());
            CodeNode to = savedMethods.get(ep.methodFqn());
            if (from != null && to != null) {
                addEdge(analysisId, from.getId(), to.getId(), EdgeType.EXPOSES, null, null, edgeEntities, dedupEdges);
            }
        }

        // CALLS & PUBLISHES
        for (CallExtractor.CallEvent ev : callEvents) {
            CodeNode caller = savedMethods.get(ev.callerMethodFqn());
            if (caller == null) continue;
            if (ev.isKafkaPublish()) {
                CodeNode topic = savedTopics.get(ev.kafkaTopicName());
                if (topic != null) {
                    addEdge(analysisId, caller.getId(), topic.getId(), EdgeType.PUBLISHES, ev.callOrder(), null, edgeEntities, dedupEdges);
                }
            } else {
                CodeNode target = savedMethods.get(ev.targetMethodFqn());
                if (target != null) {
                    addEdge(analysisId, caller.getId(), target.getId(), EdgeType.CALLS, ev.callOrder(), null, edgeEntities, dedupEdges);
                }
            }
        }

        // CONSUMES
        for (KafkaExtractor.KafkaConsumeEdge cons : kafkaConsumers) {
            CodeNode topic = savedTopics.get(cons.topicName());
            CodeNode method = savedMethods.get(cons.methodFqn());
            if (topic != null && method != null) {
                addEdge(analysisId, topic.getId(), method.getId(), EdgeType.CONSUMES, null, null, edgeEntities, dedupEdges);
            }
        }

        // READS_WRITES (for every METHOD owned by a Spring Data REPOSITORY)
        Map<String, Set<String>> methodAnnotations = new HashMap<>();
        for (ClassInfo ci : index.allClasses()) {
            for (ClassInfo.MethodInfo mi : ci.getMethods()) {
                methodAnnotations.put(ci.getFqn() + "#" + mi.name() + "(" + mi.paramCount() + ")", mi.annotations());
            }
        }
        for (Map.Entry<String, String> entry : repoToTable.entrySet()) {
            CodeNode repoClass = classByFqn.get(entry.getKey());
            CodeNode tableNode = savedTables.get(entry.getValue());
            if (repoClass == null || tableNode == null) continue;

            for (CodeNode methodNode : savedMethods.values()) {
                if (Objects.equals(methodNode.getOwnerId(), repoClass.getId())) {
                    String label = TableResolver.classifyAccessLabel(
                            methodNode.getSimpleName(),
                            methodAnnotations.get(methodNode.getFqn())
                    );
                    addEdge(analysisId, methodNode.getId(), tableNode.getId(), EdgeType.READS_WRITES, null, label, edgeEntities, dedupEdges);
                }
            }
        }

        List<CodeEdge> savedEdges = codeEdgeRepository.saveAll(edgeEntities);
        return new BuildStats(savedClassNodes.size(), savedEndpoints.size(), savedEdges.size());
    }

    private void ensureMethodNode(
            Long analysisId,
            String methodFqn,
            String methodSimpleName,
            CodeNode owner,
            boolean synthetic,
            Map<String, CodeNode> out) {
        out.computeIfAbsent(methodFqn, k -> {
            CodeNode mn = new CodeNode();
            mn.setAnalysisId(analysisId);
            mn.setKind(NodeKind.METHOD);
            mn.setFqn(methodFqn);
            mn.setSimpleName(methodSimpleName);
            mn.setOwnerId(owner.getId());
            mn.setLayer(owner.getLayer());
            mn.setModule(owner.getModule());
            mn.setFilePath(owner.getFilePath());
            mn.setSynthetic(synthetic);
            return mn;
        });
    }

    private void ensureTopicNode(Long analysisId, String topicName, Map<String, CodeNode> out) {
        out.computeIfAbsent(topicName, k -> {
            CodeNode tn = new CodeNode();
            tn.setAnalysisId(analysisId);
            tn.setKind(NodeKind.KAFKA_TOPIC);
            tn.setFqn(topicName);
            tn.setSimpleName(topicName);
            tn.setExternalRef(topicName);
            tn.setSynthetic(false);
            return tn;
        });
    }

    private void addEdge(
            Long analysisId,
            Long fromId,
            Long toId,
            EdgeType type,
            Integer callOrder,
            String label,
            List<CodeEdge> out,
            Set<String> dedup) {
        String key = fromId + "|" + toId + "|" + type.name() + "|" + (callOrder != null ? callOrder : -1);
        if (!dedup.add(key)) {
            return;
        }
        CodeEdge edge = new CodeEdge();
        edge.setAnalysisId(analysisId);
        edge.setFromId(fromId);
        edge.setToId(toId);
        edge.setType(type);
        edge.setCallOrder(callOrder);
        edge.setLabel(label);
        out.add(edge);
    }

    private String extractMethodSimpleName(String methodFqn) {
        int hash = methodFqn.indexOf('#');
        int paren = methodFqn.indexOf('(');
        if (hash >= 0 && paren > hash) {
            return methodFqn.substring(hash + 1, paren);
        }
        return methodFqn;
    }
}
