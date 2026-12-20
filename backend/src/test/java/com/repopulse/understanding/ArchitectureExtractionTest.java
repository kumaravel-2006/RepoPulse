package com.repopulse.understanding;

import com.github.javaparser.JavaParser;
import com.repopulse.understanding.architecture.ArchitectureDto;
import com.repopulse.understanding.architecture.ArchitectureExplainer;
import com.repopulse.understanding.architecture.ArchitectureMermaidWriter;
import com.repopulse.understanding.architecture.ObservationDetector;
import com.repopulse.understanding.extract.InjectionExtractor;
import com.repopulse.understanding.extract.InterfaceCollapser;
import com.repopulse.understanding.extract.LayerClassifier;
import com.repopulse.understanding.extract.ModuleResolver;
import com.repopulse.understanding.graph.CodeNode;
import com.repopulse.understanding.graph.Layer;
import com.repopulse.understanding.graph.NodeKind;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ClassInfo;
import com.repopulse.understanding.parse.ParserFactory;
import com.repopulse.understanding.parse.SourceRootDiscovery;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

class ArchitectureExtractionTest {

    private final Path fixtureRoot = Path.of("src/test/resources/fixtures/sample-shop");

    @Test
    void shouldClassifyLayersModulesInjectionsAndObservationsOnSampleShop() throws IOException {
        SourceRootDiscovery discovery = new SourceRootDiscovery();
        SourceRootDiscovery.DiscoveryResult found = discovery.discover(fixtureRoot, 5000, 1048576L);
        assertThat(found.sourceRoots()).hasSize(1);
        assertThat(found.javaFiles()).hasSize(10);

        JavaParser parser = new ParserFactory().createParser(found.sourceRoots());
        ClassIndex index = new ClassIndex();
        index.index(fixtureRoot, found.javaFiles(), parser);
        assertThat(index.getFilesParsed()).isEqualTo(10);
        assertThat(index.getParseErrors()).isZero();

        LayerClassifier classifier = new LayerClassifier();
        classifier.classifyAll(index);
        new ModuleResolver().resolveAll(index);
        InterfaceCollapser.CollapseResult collapsed = new InterfaceCollapser().collapse(index, classifier);
        List<InjectionExtractor.InjectionEdge> injections = new InjectionExtractor().extract(index, collapsed);

        // Layer classification checks
        assertThat(index.findByFqn("com.shop.order.OrderController").orElseThrow().getLayer()).isEqualTo(Layer.CONTROLLER);
        assertThat(index.findByFqn("com.shop.web.AuditController").orElseThrow().getLayer()).isEqualTo(Layer.CONTROLLER);
        assertThat(index.findByFqn("com.shop.order.OrderServiceImpl").orElseThrow().getLayer()).isEqualTo(Layer.SERVICE);
        assertThat(index.findByFqn("com.shop.payment.PaymentService").orElseThrow().getLayer()).isEqualTo(Layer.SERVICE);
        assertThat(index.findByFqn("com.shop.order.OrderRepository").orElseThrow().getLayer()).isEqualTo(Layer.REPOSITORY);
        assertThat(index.findByFqn("com.shop.order.Order").orElseThrow().getLayer()).isEqualTo(Layer.ENTITY);
        assertThat(index.findByFqn("com.shop.notification.NotificationConsumer").orElseThrow().getLayer()).isEqualTo(Layer.COMPONENT);
        assertThat(index.findByFqn("com.shop.notification.EmailSender").orElseThrow().getLayer()).isEqualTo(Layer.COMPONENT);
        assertThat(index.findByFqn("com.shop.util.PriceUtil").orElseThrow().getLayer()).isEqualTo(Layer.UTIL);

        // Interface collapsing: OrderService collapsed into OrderServiceImpl
        assertThat(collapsed.collapsedInterfaceFqns()).contains("com.shop.order.OrderService");
        assertThat(collapsed.resolveFqn("com.shop.order.OrderService")).isEqualTo("com.shop.order.OrderServiceImpl");

        // Module derivation
        assertThat(index.findByFqn("com.shop.order.OrderController").orElseThrow().getModule()).isEqualTo("order");
        assertThat(index.findByFqn("com.shop.payment.PaymentService").orElseThrow().getModule()).isEqualTo("payment");
        assertThat(index.findByFqn("com.shop.notification.NotificationConsumer").orElseThrow().getModule()).isEqualTo("notification");
        assertThat(index.findByFqn("com.shop.web.AuditController").orElseThrow().getModule()).isEqualTo("core");

        // Injections (redirected through collapsed OrderService -> OrderServiceImpl)
        assertThat(injections).contains(
                new InjectionExtractor.InjectionEdge("com.shop.order.OrderController", "com.shop.order.OrderServiceImpl"),
                new InjectionExtractor.InjectionEdge("com.shop.order.OrderServiceImpl", "com.shop.payment.PaymentService"),
                new InjectionExtractor.InjectionEdge("com.shop.order.OrderServiceImpl", "com.shop.order.OrderRepository"),
                new InjectionExtractor.InjectionEdge("com.shop.notification.NotificationConsumer", "com.shop.notification.EmailSender"),
                new InjectionExtractor.InjectionEdge("com.shop.web.AuditController", "com.shop.order.OrderRepository")
        );

        // Build CodeNodes for observation & Mermaid checks
        Map<String, CodeNode> nodesByFqn = new LinkedHashMap<>();
        long idSeq = 1L;
        for (ClassInfo ci : index.allClasses()) {
            if (collapsed.collapsedInterfaceFqns().contains(ci.getFqn())) {
                continue;
            }
            CodeNode n = new CodeNode();
            try {
                var idField = CodeNode.class.getDeclaredField("id");
                idField.setAccessible(true);
                idField.set(n, idSeq++);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
            n.setKind(NodeKind.CLASS);
            n.setFqn(ci.getFqn());
            n.setSimpleName(ci.getSimpleName());
            n.setLayer(ci.getLayer());
            n.setModule(ci.getModule());
            nodesByFqn.put(ci.getFqn(), n);
        }

        List<ObservationDetector.ClassDep> deps = injections.stream()
                .map(e -> new ObservationDetector.ClassDep(nodesByFqn.get(e.fromFqn()), nodesByFqn.get(e.toFqn())))
                .toList();

        Map<Long, String> labels = new HashMap<>();
        Set<Long> visibleIds = new HashSet<>();
        for (CodeNode n : nodesByFqn.values()) {
            labels.put(n.getId(), n.getSimpleName());
            if (n.getLayer().isAlwaysVisible()) {
                visibleIds.add(n.getId());
            }
        }

        List<ArchitectureDto.Observation> observations = new ObservationDetector().detect(
                new ArrayList<>(nodesByFqn.values()), deps, labels, visibleIds
        );

        assertThat(observations)
                .anyMatch(o -> "LAYER_VIOLATION".equals(o.type())
                        && "AuditController".equals(o.from())
                        && "OrderRepository".equals(o.to())
                        && "controller-to-repository".equals(o.rule()));
        assertThat(observations)
                .noneMatch(o -> "CYCLE".equals(o.type()));
        assertThat(observations)
                .anyMatch(o -> "HUB".equals(o.type())
                        && "OrderRepository".equals(o.name())
                        && Integer.valueOf(2).equals(o.fanIn()));

        // Mermaid determinism check
        List<ArchitectureDto.ArchNode> archNodes = nodesByFqn.values().stream()
                .filter(n -> n.getLayer().isAlwaysVisible())
                .map(n -> new ArchitectureDto.ArchNode(
                        "n" + n.getId(), n.getId(), "CLASS", n.getSimpleName(), n.getLayer(), n.getModule(),
                        n.getFilePath(), null, null, 0, 0
                ))
                .toList();
        List<ArchitectureDto.ArchEdge> archEdges = deps.stream()
                .map(d -> new ArchitectureDto.ArchEdge("n" + d.from().getId(), "n" + d.to().getId(), "DEPENDS", 1))
                .toList();

        ArchitectureMermaidWriter writer = new ArchitectureMermaidWriter();
        String mermaid1 = writer.write(ArchitectureDto.Granularity.CLASS, archNodes, archEdges);
        String mermaid2 = writer.write(ArchitectureDto.Granularity.CLASS, archNodes, archEdges);
        assertThat(mermaid1).isEqualTo(mermaid2);
        assertThat(mermaid1).startsWith("flowchart LR");
        assertThat(mermaid1).contains("subgraph sg_CONTROLLER[\"Controllers\"]");
        assertThat(mermaid1).contains("subgraph sg_SERVICE[\"Services\"]");

        List<ArchitectureDto.ExplanationSection> explanation = new ArchitectureExplainer().explain(
                new ArrayList<>(nodesByFqn.values()), List.of(), List.of(), 0, archNodes, observations
        );
        assertThat(explanation).extracting(ArchitectureDto.ExplanationSection::title)
                .contains("Overview", "Layers & Data Flow", "Key classes", "Observations", "Caveat");
    }

    @Test
    void shouldDetectMicroservicesAndGroupMermaidByService() {
        CodeNode bookingCtrl = new CodeNode();
        bookingCtrl.setKind(NodeKind.CLASS);
        bookingCtrl.setSimpleName("BookingController");
        bookingCtrl.setLayer(Layer.CONTROLLER);
        bookingCtrl.setModule("booking");
        bookingCtrl.setFilePath("booking-service/src/main/java/com/booking/BookingController.java");

        CodeNode paymentSvc = new CodeNode();
        paymentSvc.setKind(NodeKind.CLASS);
        paymentSvc.setSimpleName("PaymentService");
        paymentSvc.setLayer(Layer.SERVICE);
        paymentSvc.setModule("payment");
        paymentSvc.setFilePath("payment-service/src/main/java/com/payment/PaymentService.java");

        List<ArchitectureDto.ArchNode> archNodes = List.of(
                new ArchitectureDto.ArchNode("n1", 1L, "CLASS", "BookingController", Layer.CONTROLLER, "booking", bookingCtrl.getFilePath(), null, null, 0, 0),
                new ArchitectureDto.ArchNode("n2", 2L, "CLASS", "PaymentService", Layer.SERVICE, "payment", paymentSvc.getFilePath(), null, null, 0, 0)
        );

        String mermaid = new ArchitectureMermaidWriter().write(ArchitectureDto.Granularity.CLASS, archNodes, List.of());
        assertThat(mermaid).contains("subgraph svc_booking_service[\"Service: booking-service\"]");
        assertThat(mermaid).contains("subgraph svc_payment_service[\"Service: payment-service\"]");

        List<ArchitectureDto.ExplanationSection> explanation = new ArchitectureExplainer().explain(
                List.of(bookingCtrl, paymentSvc), List.of(), List.of(), 0, archNodes, List.of()
        );
        assertThat(explanation).extracting(ArchitectureDto.ExplanationSection::title)
                .contains("Overview", "Microservices", "Layers & Data Flow", "Caveat");
        assertThat(explanation.get(1).text()).contains("booking-service", "payment-service");
    }

    @Test
    void shouldSkipSyntaxErrorFileAndContinueParsingValidFiles(@TempDir Path tempDir) throws IOException {
        Path javaRoot = tempDir.resolve("src/main/java/com/demo");
        Files.createDirectories(javaRoot);
        Files.writeString(javaRoot.resolve("GoodService.java"),
                "package com.demo;\nimport org.springframework.stereotype.Service;\n@Service public class GoodService {}");
        Files.writeString(javaRoot.resolve("Broken.java"),
                "package com.demo;\npublic class Broken { this is not valid java !!!");

        SourceRootDiscovery.DiscoveryResult found = new SourceRootDiscovery().discover(tempDir, 5000, 1048576L);
        JavaParser parser = new ParserFactory().createParser(found.sourceRoots());
        ClassIndex index = new ClassIndex();
        index.index(tempDir, found.javaFiles(), parser);

        assertThat(index.getFilesParsed()).isEqualTo(1);
        assertThat(index.getParseErrors()).isEqualTo(1);
        assertThat(index.findByFqn("com.demo.GoodService")).isPresent();
    }
}
