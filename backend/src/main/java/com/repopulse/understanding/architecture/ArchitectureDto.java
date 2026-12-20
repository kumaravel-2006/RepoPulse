package com.repopulse.understanding.architecture;

import com.repopulse.entity.RiskLevel;
import com.repopulse.understanding.graph.Layer;

import java.util.List;

public final class ArchitectureDto {

    private ArchitectureDto() {}

    public enum Granularity {
        AUTO, CLASS, MODULE, LAYER
    }

    public record RequestOptions(
            Granularity granularity,
            boolean includeDto,
            boolean includeConfig,
            boolean includeUtil,
            boolean includeEntity
    ) {
        public String cacheKey() {
            return granularity.name() + "|" + includeDto + "|" + includeConfig + "|" + includeUtil + "|" + includeEntity;
        }
    }

    public record ExplanationSection(String title, String text) {}

    public record ArchNode(
            String id,
            Long dbId,
            String kind,
            String label,
            Layer layer,
            String module,
            String filePath,
            RiskLevel riskLevel,
            Double riskScore,
            int fanIn,
            int fanOut
    ) {}

    public record ArchEdge(
            String from,
            String to,
            String type,
            int weight
    ) {}

    public record Observation(
            String type,
            String from,
            String to,
            String rule,
            List<String> members,
            Boolean truncated,
            String name,
            Integer fanIn
    ) {
        public static Observation layerViolation(String from, String to, String rule) {
            return new Observation("LAYER_VIOLATION", from, to, rule, null, null, null, null);
        }

        public static Observation cycle(List<String> members, boolean truncated) {
            return new Observation("CYCLE", null, null, null, members, truncated ? true : null, null, null);
        }

        public static Observation hub(String name, int fanIn) {
            return new Observation("HUB", null, null, null, null, null, name, fanIn);
        }
    }

    public record ArchitectureViewResponse(
            Long analysisId,
            Granularity granularity,
            String mermaid,
            List<ExplanationSection> explanation,
            List<ArchNode> nodes,
            List<ArchEdge> edges,
            List<Observation> observations,
            List<String> warnings
    ) {}
}
