package com.repopulse.understanding;

import com.github.javaparser.JavaParser;
import com.repopulse.understanding.architecture.ArchitectureDto;
import com.repopulse.understanding.extract.*;
import com.repopulse.understanding.flow.*;
import com.repopulse.understanding.graph.*;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;
import com.repopulse.understanding.parse.ParserFactory;
import com.repopulse.understanding.parse.SourceRootDiscovery;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class RequestFlowExtractionTest {

    private final Path fixtureRoot = Path.of("src/test/resources/fixtures/sample-shop");

    private record FixtureGraph(
            List<CodeNode> nodes,
            List<CodeEdge> edges,
            CodeNode postOrdersEndpoint
    ) {}

    private FixtureGraph buildFixtureGraph() throws IOException {
        SourceRootDiscovery.DiscoveryResult found = new SourceRootDiscovery().discover(fixtureRoot, 5000, 1048576L);
        JavaParser parser = new ParserFactory().createParser(found.sourceRoots());
        ClassIndex index = new ClassIndex();
        index.index(fixtureRoot, found.javaFiles(), parser);

        LayerClassifier classifier = new LayerClassifier();
        classifier.classifyAll(index);
        new ModuleResolver().resolveAll(index);
        InterfaceCollapser.CollapseResult collapseResult = new InterfaceCollapser().collapse(index, classifier);

        KafkaExtractor kafkaExtractor = new KafkaExtractor();
        kafkaExtractor.loadContext(fixtureRoot, index);
        List<EndpointExtractor.ExtractedEndpoint> endpoints = new EndpointExtractor().extract(index, collapseResult);
        CallExtractor.ExtractionResult callResult = new CallExtractor().extract(index, collapseResult, classifier, kafkaExtractor);
        List<KafkaExtractor.KafkaConsumeEdge> consumers = kafkaExtractor.extractConsumers(index, collapseResult);
        Map<String, String> repoToTable = new TableResolver().resolveRepositoryTables(index, classifier);

        long idSeq = 1L;
        Map<String, CodeNode> classByFqn = new LinkedHashMap<>();
        Map<String, CodeNode> methodByFqn = new LinkedHashMap<>();
        Map<String, CodeNode> endpointByFqn = new LinkedHashMap<>();
        Map<String, CodeNode> topicByName = new LinkedHashMap<>();
        Map<String, CodeNode> tableByName = new LinkedHashMap<>();
        List<CodeNode> allNodes = new ArrayList<>();

        for (ClassInfo ci : index.allClasses()) {
            if (collapseResult.collapsedInterfaceFqns().contains(ci.getFqn())) continue;
            CodeNode cn = newNode(idSeq++, NodeKind.CLASS, ci.getFqn(), ci.getSimpleName());
            cn.setLayer(ci.getLayer());
            cn.setModule(ci.getModule());
            cn.setFilePath(ci.getFilePath());
            classByFqn.put(ci.getFqn(), cn);
            allNodes.add(cn);
        }

        for (EndpointExtractor.ExtractedEndpoint ep : endpoints) {
            CodeNode owner = classByFqn.get(ep.ownerFqn());
            if (!methodByFqn.containsKey(ep.methodFqn())) {
                CodeNode mn = newNode(idSeq++, NodeKind.METHOD, ep.methodFqn(), ep.methodName());
                mn.setOwnerId(owner.getId());
                mn.setLayer(owner.getLayer());
                methodByFqn.put(ep.methodFqn(), mn);
                allNodes.add(mn);
            }
            CodeNode en = newNode(idSeq++, NodeKind.ENDPOINT, ep.endpointFqn(), ep.httpMethod() + " " + ep.httpPath());
            en.setHttpMethod(ep.httpMethod());
            en.setHttpPath(ep.httpPath());
            en.setOwnerId(owner.getId());
            endpointByFqn.put(ep.endpointFqn(), en);
            allNodes.add(en);
        }

        for (CallExtractor.CallEvent ev : callResult.events()) {
            CodeNode callerOwner = classByFqn.get(ev.callerOwnerFqn());
            if (!methodByFqn.containsKey(ev.callerMethodFqn())) {
                String name = ev.callerMethodFqn().substring(ev.callerMethodFqn().indexOf('#') + 1, ev.callerMethodFqn().indexOf('('));
                CodeNode mn = newNode(idSeq++, NodeKind.METHOD, ev.callerMethodFqn(), name);
                mn.setOwnerId(callerOwner.getId());
                mn.setLayer(callerOwner.getLayer());
                methodByFqn.put(ev.callerMethodFqn(), mn);
                allNodes.add(mn);
            }
            if (ev.isKafkaPublish()) {
                if (!topicByName.containsKey(ev.kafkaTopicName())) {
                    CodeNode tn = newNode(idSeq++, NodeKind.KAFKA_TOPIC, ev.kafkaTopicName(), ev.kafkaTopicName());
                    tn.setExternalRef(ev.kafkaTopicName());
                    topicByName.put(ev.kafkaTopicName(), tn);
                    allNodes.add(tn);
                }
            } else if (!methodByFqn.containsKey(ev.targetMethodFqn())) {
                CodeNode targetOwner = classByFqn.get(ev.targetOwnerFqn());
                CodeNode mn = newNode(idSeq++, NodeKind.METHOD, ev.targetMethodFqn(), ev.targetMethodName());
                mn.setOwnerId(targetOwner.getId());
                mn.setLayer(targetOwner.getLayer());
                mn.setSynthetic(ev.targetSynthetic());
                methodByFqn.put(ev.targetMethodFqn(), mn);
                allNodes.add(mn);
            }
        }

        for (KafkaExtractor.KafkaConsumeEdge cons : consumers) {
            CodeNode owner = classByFqn.get(cons.ownerFqn());
            if (!methodByFqn.containsKey(cons.methodFqn())) {
                CodeNode mn = newNode(idSeq++, NodeKind.METHOD, cons.methodFqn(), cons.methodName());
                mn.setOwnerId(owner.getId());
                mn.setLayer(owner.getLayer());
                methodByFqn.put(cons.methodFqn(), mn);
                allNodes.add(mn);
            }
            if (!topicByName.containsKey(cons.topicName())) {
                CodeNode tn = newNode(idSeq++, NodeKind.KAFKA_TOPIC, cons.topicName(), cons.topicName());
                tn.setExternalRef(cons.topicName());
                topicByName.put(cons.topicName(), tn);
                allNodes.add(tn);
            }
        }

        for (String table : repoToTable.values()) {
            if (!tableByName.containsKey(table)) {
                CodeNode tn = newNode(idSeq++, NodeKind.TABLE, table, table);
                tn.setExternalRef(table);
                tableByName.put(table, tn);
                allNodes.add(tn);
            }
        }

        List<CodeEdge> allEdges = new ArrayList<>();
        for (EndpointExtractor.ExtractedEndpoint ep : endpoints) {
            allEdges.add(newEdge(endpointByFqn.get(ep.endpointFqn()).getId(), methodByFqn.get(ep.methodFqn()).getId(), EdgeType.EXPOSES, null, null));
        }
        for (CallExtractor.CallEvent ev : callResult.events()) {
            Long callerId = methodByFqn.get(ev.callerMethodFqn()).getId();
            if (ev.isKafkaPublish()) {
                allEdges.add(newEdge(callerId, topicByName.get(ev.kafkaTopicName()).getId(), EdgeType.PUBLISHES, ev.callOrder(), null));
            } else {
                allEdges.add(newEdge(callerId, methodByFqn.get(ev.targetMethodFqn()).getId(), EdgeType.CALLS, ev.callOrder(), null));
            }
        }
        for (KafkaExtractor.KafkaConsumeEdge cons : consumers) {
            allEdges.add(newEdge(topicByName.get(cons.topicName()).getId(), methodByFqn.get(cons.methodFqn()).getId(), EdgeType.CONSUMES, null, null));
        }
        for (Map.Entry<String, String> e : repoToTable.entrySet()) {
            CodeNode repoNode = classByFqn.get(e.getKey());
            CodeNode tableNode = tableByName.get(e.getValue());
            for (CodeNode m : methodByFqn.values()) {
                if (Objects.equals(m.getOwnerId(), repoNode.getId())) {
                    String label = TableResolver.classifyAccessLabel(m.getSimpleName(), Set.of());
                    allEdges.add(newEdge(m.getId(), tableNode.getId(), EdgeType.READS_WRITES, null, label));
                }
            }
        }

        CodeNode postOrders = endpointByFqn.values().stream()
                .filter(ep -> "POST".equals(ep.getHttpMethod()) && "/orders".equals(ep.getHttpPath()))
                .findFirst()
                .orElseThrow();

        return new FixtureGraph(allNodes, allEdges, postOrders);
    }

    @Test
    void shouldExtractEndpointsTablesKafkaAndWalkExact8StepPostOrdersFlow() throws IOException {
        FixtureGraph fg = buildFixtureGraph();

        // Endpoints
        assertThat(fg.nodes().stream().filter(n -> n.getKind() == NodeKind.ENDPOINT))
                .extracting(CodeNode::getSimpleName)
                .containsExactlyInAnyOrder("POST /orders", "GET /orders/{id}", "GET /audit");

        // Table
        assertThat(fg.nodes().stream().filter(n -> n.getKind() == NodeKind.TABLE))
                .extracting(CodeNode::getSimpleName)
                .containsExactly("orders");

        // Default flow for POST /orders (8 steps)
        FlowWalker walker = new FlowWalker();
        FlowWalker.WalkResult result = walker.walk(
                fg.postOrdersEndpoint(), fg.nodes(), fg.edges(),
                new FlowWalker.WalkOptions(8, false, true, 60)
        );

        assertThat(result.steps()).hasSize(8);
        assertThat(result.steps().get(0).type()).isEqualTo(FlowDto.StepType.ENTRY);
        assertThat(result.steps().get(0).to()).isEqualTo("OrderController");
        assertThat(result.steps().get(1).label()).isEqualTo("createOrder()");
        assertThat(result.steps().get(2).to()).isEqualTo("PaymentService");
        assertThat(result.steps().get(2).label()).isEqualTo("charge()");
        assertThat(result.steps().get(3).to()).isEqualTo("OrderRepository");
        assertThat(result.steps().get(3).label()).isEqualTo("save()");
        assertThat(result.steps().get(4).type()).isEqualTo(FlowDto.StepType.DB_WRITE);
        assertThat(result.steps().get(4).tableName()).isEqualTo("orders");
        assertThat(result.steps().get(5).type()).isEqualTo(FlowDto.StepType.PUBLISH);
        assertThat(result.steps().get(5).topicName()).isEqualTo("order-created");
        assertThat(result.steps().get(6).type()).isEqualTo(FlowDto.StepType.CONSUME);
        assertThat(result.steps().get(6).async()).isTrue();
        assertThat(result.steps().get(6).to()).isEqualTo("NotificationConsumer");
        assertThat(result.steps().get(7).type()).isEqualTo(FlowDto.StepType.SYNC_CALL);
        assertThat(result.steps().get(7).async()).isTrue();
        assertThat(result.steps().get(7).to()).isEqualTo("EmailSender");

        // Mermaid sequence diagram
        String mermaid = new SequenceMermaidWriter().write(result.steps());
        assertThat(mermaid).startsWith("sequenceDiagram");
        assertThat(mermaid).contains("rect rgb(240,240,255)");
        assertThat(mermaid).contains("p0->>p1: POST /orders");
    }

    @Test
    void shouldRespectIncludeUtilIncludeAsyncAndMaxDepthOptions() throws IOException {
        FixtureGraph fg = buildFixtureGraph();
        FlowWalker walker = new FlowWalker();

        // includeUtil = true adds PriceUtil.round() before PaymentService.charge()
        FlowWalker.WalkResult withUtil = walker.walk(
                fg.postOrdersEndpoint(), fg.nodes(), fg.edges(),
                new FlowWalker.WalkOptions(8, true, true, 60)
        );
        assertThat(withUtil.steps().get(2).to()).isEqualTo("PriceUtil");
        assertThat(withUtil.steps().get(2).label()).isEqualTo("round()");

        // includeAsync = false omits steps 7 and 8, explainer still names topic
        FlowWalker.WalkResult noAsync = walker.walk(
                fg.postOrdersEndpoint(), fg.nodes(), fg.edges(),
                new FlowWalker.WalkOptions(8, false, false, 60)
        );
        assertThat(noAsync.steps()).hasSize(6);
        List<ArchitectureDto.ExplanationSection> expl = new FlowExplainer().explain(
                new FlowDto.EndpointSummary(fg.postOrdersEndpoint().getId(), "POST", "/orders", "OrderController#create", null),
                noAsync.steps(),
                List.of()
        );
        assertThat(expl).anyMatch(s -> "Asynchronous effects".equals(s.title()) && s.text().contains("order-created"));

        // maxDepth = 2 stops after OrderController -> OrderServiceImpl and emits NOTE
        FlowWalker.WalkResult shallow = walker.walk(
                fg.postOrdersEndpoint(), fg.nodes(), fg.edges(),
                new FlowWalker.WalkOptions(2, false, true, 60)
        );
        assertThat(shallow.steps()).extracting(FlowDto.FlowStep::type)
                .containsExactly(FlowDto.StepType.ENTRY, FlowDto.StepType.SYNC_CALL, FlowDto.StepType.NOTE);
        assertThat(shallow.steps().get(2).label()).isEqualTo("Deeper calls omitted");
    }

    @Test
    void shouldHandleRecursiveMethodWithoutInfiniteLoop() {
        CodeNode ctrl = newNode(1L, NodeKind.CLASS, "com.demo.LoopController", "LoopController");
        ctrl.setLayer(Layer.CONTROLLER);
        CodeNode svc = newNode(2L, NodeKind.CLASS, "com.demo.LoopService", "LoopService");
        svc.setLayer(Layer.SERVICE);
        CodeNode ep = newNode(3L, NodeKind.ENDPOINT, "GET /loop@com.demo.LoopController#go(0)", "GET /loop");
        ep.setHttpMethod("GET");
        ep.setHttpPath("/loop");
        ep.setOwnerId(1L);
        CodeNode ctrlMethod = newNode(4L, NodeKind.METHOD, "com.demo.LoopController#go(0)", "go");
        ctrlMethod.setOwnerId(1L);
        ctrlMethod.setLayer(Layer.CONTROLLER);
        CodeNode svcMethod = newNode(5L, NodeKind.METHOD, "com.demo.LoopService#recurse(0)", "recurse");
        svcMethod.setOwnerId(2L);
        svcMethod.setLayer(Layer.SERVICE);

        List<CodeEdge> edges = List.of(
                newEdge(3L, 4L, EdgeType.EXPOSES, null, null),
                newEdge(4L, 5L, EdgeType.CALLS, 1, null),
                newEdge(5L, 5L, EdgeType.CALLS, 1, null)
        );

        FlowWalker.WalkResult result = new FlowWalker().walk(
                ep, List.of(ctrl, svc, ep, ctrlMethod, svcMethod), edges,
                new FlowWalker.WalkOptions(8, false, true, 60)
        );
        assertThat(result.steps()).anyMatch(s -> s.type() == FlowDto.StepType.NOTE && s.label().startsWith("Recursion:"));
    }

    private CodeNode newNode(long id, NodeKind kind, String fqn, String simpleName) {
        CodeNode n = new CodeNode();
        try {
            var f = CodeNode.class.getDeclaredField("id");
            f.setAccessible(true);
            f.set(n, id);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        n.setKind(kind);
        n.setFqn(fqn);
        n.setSimpleName(simpleName);
        return n;
    }

    private CodeEdge newEdge(Long fromId, Long toId, EdgeType type, Integer order, String label) {
        CodeEdge e = new CodeEdge();
        e.setFromId(fromId);
        e.setToId(toId);
        e.setType(type);
        e.setCallOrder(order);
        e.setLabel(label);
        return e;
    }
}
