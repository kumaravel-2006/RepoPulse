package com.repopulse.understanding.flow;

import com.repopulse.entity.RiskLevel;
import com.repopulse.understanding.architecture.ArchitectureDto;
import com.repopulse.understanding.graph.Layer;

import java.util.List;

public final class FlowDto {

    private FlowDto() {}

    public enum StepType {
        ENTRY,
        SYNC_CALL,
        DB_READ,
        DB_WRITE,
        DB_ACCESS,
        PUBLISH,
        CONSUME,
        NOTE
    }

    public record EndpointSummary(
            Long endpointId,
            String httpMethod,
            String path,
            String handler,
            RiskLevel riskLevel
    ) {}

    public record EndpointsResponse(
            List<EndpointSummary> endpoints,
            String message
    ) {}

    public record FlowStep(
            int index,
            StepType type,
            String from,
            String to,
            String label,
            int depth,
            boolean async,
            Layer layer,
            RiskLevel riskLevel,
            String filePath,
            String tableName,
            String topicName,
            Boolean polymorphic,
            Integer implementationCount
    ) {}

    public record FlowViewResponse(
            Long analysisId,
            EndpointSummary endpoint,
            String mermaid,
            List<FlowStep> steps,
            List<ArchitectureDto.ExplanationSection> explanation,
            List<String> warnings
    ) {}
}
