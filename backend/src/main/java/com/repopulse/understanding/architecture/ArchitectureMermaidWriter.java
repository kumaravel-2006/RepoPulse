package com.repopulse.understanding.architecture;

import com.repopulse.entity.RiskLevel;
import com.repopulse.understanding.graph.Layer;

import java.util.*;

public class ArchitectureMermaidWriter {

    private static final List<Layer> LAYER_ORDER = List.of(
            Layer.CONTROLLER,
            Layer.SERVICE,
            Layer.COMPONENT,
            Layer.REPOSITORY,
            Layer.ENTITY,
            Layer.CONFIG,
            Layer.DTO,
            Layer.UTIL,
            Layer.OTHER
    );

    public String write(
            ArchitectureDto.Granularity granularity,
            List<ArchitectureDto.ArchNode> nodes,
            List<ArchitectureDto.ArchEdge> edges) {

        if (nodes.isEmpty()) {
            return "flowchart LR";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("flowchart LR\n");

        List<ArchitectureDto.ArchNode> classNodes = nodes.stream()
                .filter(n -> !"TABLE".equals(n.kind()) && !"KAFKA_TOPIC".equals(n.kind()))
                .toList();

        List<ArchitectureDto.ArchNode> infraNodes = nodes.stream()
                .filter(n -> "TABLE".equals(n.kind()) || "KAFKA_TOPIC".equals(n.kind()))
                .sorted(Comparator.comparing(ArchitectureDto.ArchNode::id))
                .toList();

        if (granularity == ArchitectureDto.Granularity.CLASS) {
            List<String> services = classNodes.stream()
                    .map(n -> extractServiceName(n.filePath()))
                    .filter(Objects::nonNull)
                    .distinct()
                    .sorted()
                    .toList();

            if (services.size() >= 2) {
                for (String service : services) {
                    List<ArchitectureDto.ArchNode> inService = classNodes.stream()
                            .filter(n -> service.equals(extractServiceName(n.filePath())))
                            .sorted(Comparator.comparing(ArchitectureDto.ArchNode::id))
                            .toList();
                    if (inService.isEmpty()) {
                        continue;
                    }
                    String sgId = "svc_" + service.replaceAll("[^A-Za-z0-9_]", "_");
                    sb.append("  subgraph ").append(sgId)
                            .append("[\"Service: ").append(escapeLabel(service)).append("\"]\n");
                    for (ArchitectureDto.ArchNode node : inService) {
                        sb.append("    ").append(node.id())
                                .append("[\"").append(escapeLabel(node.label())).append("\"]\n");
                    }
                    sb.append("  end\n");
                }
                List<ArchitectureDto.ArchNode> shared = classNodes.stream()
                        .filter(n -> extractServiceName(n.filePath()) == null)
                        .sorted(Comparator.comparing(ArchitectureDto.ArchNode::id))
                        .toList();
                if (!shared.isEmpty()) {
                    sb.append("  subgraph sg_SHARED[\"Shared\"]\n");
                    for (ArchitectureDto.ArchNode node : shared) {
                        sb.append("    ").append(node.id())
                                .append("[\"").append(escapeLabel(node.label())).append("\"]\n");
                    }
                    sb.append("  end\n");
                }
            } else {
                for (Layer layer : LAYER_ORDER) {
                    List<ArchitectureDto.ArchNode> inLayer = classNodes.stream()
                            .filter(n -> n.layer() == layer)
                            .sorted(Comparator.comparing(ArchitectureDto.ArchNode::id))
                            .toList();
                    if (inLayer.isEmpty()) {
                        continue;
                    }
                    sb.append("  subgraph sg_").append(layer.name())
                            .append("[\"").append(escapeLabel(layer.getPluralTitle())).append("\"]\n");
                    for (ArchitectureDto.ArchNode node : inLayer) {
                        sb.append("    ").append(node.id())
                                .append("[\"").append(escapeLabel(node.label())).append("\"]\n");
                    }
                    sb.append("  end\n");
                }
            }
        } else {
            List<ArchitectureDto.ArchNode> sorted = classNodes.stream()
                    .sorted(Comparator.comparing(ArchitectureDto.ArchNode::id))
                    .toList();
            for (ArchitectureDto.ArchNode node : sorted) {
                sb.append("  ").append(node.id())
                        .append("[\"").append(escapeLabel(node.label())).append("\"]\n");
            }
        }

        for (ArchitectureDto.ArchNode infra : infraNodes) {
            if ("TABLE".equals(infra.kind())) {
                sb.append("  ").append(infra.id())
                        .append("[(\"").append(escapeLabel(infra.label())).append("\")]\n");
            } else {
                sb.append("  ").append(infra.id())
                        .append("{{\"").append(escapeLabel(infra.label())).append("\"}}\n");
            }
        }

        List<ArchitectureDto.ArchEdge> sortedEdges = edges.stream()
                .sorted(Comparator
                        .comparing(ArchitectureDto.ArchEdge::from)
                        .thenComparing(ArchitectureDto.ArchEdge::to)
                        .thenComparing(ArchitectureDto.ArchEdge::type))
                .toList();

        for (ArchitectureDto.ArchEdge edge : sortedEdges) {
            String arrow = switch (edge.type()) {
                case "PUBLISHES", "CONSUMES" -> "-.->";
                case "READS_WRITES" -> "==>";
                default -> "-->";
            };
            sb.append("  ").append(edge.from()).append(" ").append(arrow);
            if (edge.weight() > 1) {
                sb.append("|").append(edge.weight()).append("|");
            }
            sb.append(" ").append(edge.to()).append("\n");
        }

        boolean hasHigh = nodes.stream().anyMatch(n -> n.riskLevel() == RiskLevel.HIGH);
        boolean hasMed = nodes.stream().anyMatch(n -> n.riskLevel() == RiskLevel.MEDIUM);
        boolean hasLow = nodes.stream().anyMatch(n -> n.riskLevel() == RiskLevel.LOW);

        if (hasHigh || hasMed || hasLow) {
            if (hasHigh) {
                sb.append("  classDef high fill:#f8d7da,stroke:#c0392b;\n");
            }
            if (hasMed) {
                sb.append("  classDef medium fill:#fff3cd,stroke:#d68910;\n");
            }
            if (hasLow) {
                sb.append("  classDef low fill:#d4edda,stroke:#1e8449;\n");
            }
            for (ArchitectureDto.ArchNode node : nodes) {
                if (node.riskLevel() != null) {
                    sb.append("  class ").append(node.id()).append(" ")
                            .append(node.riskLevel().name().toLowerCase()).append(";\n");
                }
            }
        }

        return sb.toString().stripTrailing();
    }

    private String escapeLabel(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\"", "'").replace("\r", " ").replace("\n", " ");
    }

    public static String extractServiceName(String filePath) {
        if (filePath == null) {
            return null;
        }
        String norm = filePath.replace('\\', '/');
        int idx = norm.indexOf("/src/main/java/");
        if (idx <= 0) {
            return null;
        }
        return norm.substring(0, idx);
    }
}
