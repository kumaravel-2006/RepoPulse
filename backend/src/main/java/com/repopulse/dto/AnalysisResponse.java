package com.repopulse.dto;

import com.repopulse.entity.Analysis;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.RiskLevel;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * API representation of a repository analysis lifecycle and computed metrics.
 */
public record AnalysisResponse(
        Long analysisId,
        Long repositoryId,
        String repositoryFullName,
        AnalysisStatus status,
        Instant startedAt,
        Instant completedAt,
        BigDecimal riskScore,
        RiskLevel riskLevel,
        String riskExplanation,
        double complexityRisk,
        double couplingRisk,
        double cohesionRisk,
        double sizeRisk,
        double codeSmellRisk,
        double dependencyRisk,
        double architectureRisk,
        double churnRisk,
        double hotspotRisk,
        int totalFiles,
        int analyzedFiles,
        int failedFiles,
        int totalLinesOfCode,
        int totalClasses,
        int totalMethods,
        double averageMethodComplexity,
        int maxMethodComplexity,
        int complexMethods,
        int totalClassMethods,
        int totalClassFields,
        int maxClassLoc,
        int totalDependencies,
        double averageClassDependencies,
        int maxClassDependencies,
        int highlyCoupledClasses,
        int totalSharedFieldPairs,
        double averageClassCohesion,
        int lowCohesionClasses,
        double averageClassLoc,
        double averageMethodLoc,
        double complexMethodPercentage,
        double highlyCoupledClassPercentage,
        double lowCohesionClassPercentage,
        AnalysisDetails details,
        String errorMessage
) {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    public static AnalysisResponse from(Analysis analysis, Long repositoryId, String repositoryFullName) {
        AnalysisDetails parsedDetails = parseDetails(analysis.getDetailsJson());
        return new AnalysisResponse(
                analysis.getId(),
                repositoryId,
                repositoryFullName,
                analysis.getStatus(),
                analysis.getStartedAt(),
                analysis.getCompletedAt(),
                analysis.getRiskScore(),
                analysis.getRiskLevel(),
                analysis.getRiskExplanation(),
                safeDouble(analysis.getComplexityRisk()),
                safeDouble(analysis.getCouplingRisk()),
                safeDouble(analysis.getCohesionRisk()),
                safeDouble(analysis.getSizeRisk()),
                safeDouble(analysis.getCodeSmellRisk()),
                safeDouble(analysis.getDependencyRisk()),
                safeDouble(analysis.getArchitectureRisk()),
                safeDouble(analysis.getChurnRisk()),
                safeDouble(analysis.getHotspotRisk()),
                analysis.getTotalFiles(),
                analysis.getAnalyzedFiles(),
                analysis.getFailedFiles(),
                analysis.getTotalLinesOfCode(),
                analysis.getTotalClasses(),
                analysis.getTotalMethods(),
                analysis.getAverageMethodComplexity(),
                analysis.getMaxMethodComplexity(),
                analysis.getComplexMethods(),
                analysis.getTotalClassMethods(),
                analysis.getTotalClassFields(),
                analysis.getMaxClassLoc(),
                analysis.getTotalDependencies(),
                analysis.getAverageClassDependencies(),
                analysis.getMaxClassDependencies(),
                analysis.getHighlyCoupledClasses(),
                analysis.getTotalSharedFieldPairs(),
                analysis.getAverageClassCohesion(),
                analysis.getLowCohesionClasses(),
                analysis.getAverageClassLoc(),
                analysis.getAverageMethodLoc(),
                analysis.getComplexMethodPercentage(),
                analysis.getHighlyCoupledClassPercentage(),
                analysis.getLowCohesionClassPercentage(),
                parsedDetails,
                analysis.getErrorMessage()
        );
    }

    private static double safeDouble(Double value) {
        return value != null ? value : 0.0;
    }

    private static AnalysisDetails parseDetails(String detailsJson) {
        if (detailsJson == null || detailsJson.isBlank()) {
            return null;
        }
        try {
            return JSON_MAPPER.readValue(detailsJson, AnalysisDetails.class);
        } catch (Exception ignored) {
            return null;
        }
    }
}
