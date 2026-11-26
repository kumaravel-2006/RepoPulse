package com.repopulse.dto;

import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.PullRequestAnalysis;
import com.repopulse.entity.RiskLevel;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * API response DTO for Pull Request analysis status and risk summary.
 */
public record PullRequestAnalysisResponse(
        Long prAnalysisId,
        Long repositoryId,
        String repositoryFullName,
        int prNumber,
        String prTitle,
        String headSha,
        String baseSha,
        AnalysisStatus status,
        int changedFilesCount,
        int analyzedJavaFilesCount,
        int totalAdditions,
        int totalDeletions,
        int totalCodeSmells,
        int complexMethodsCount,
        int maxMethodComplexity,
        BigDecimal riskScore,
        RiskLevel riskLevel,
        String riskExplanation,
        String commentUrl,
        String errorMessage,
        Instant startedAt,
        Instant completedAt,
        Instant createdAt
) {
    public static PullRequestAnalysisResponse from(
            PullRequestAnalysis entity,
            Long repositoryId,
            String repositoryFullName) {

        return new PullRequestAnalysisResponse(
                entity.getId(),
                repositoryId,
                repositoryFullName,
                entity.getPrNumber(),
                entity.getPrTitle(),
                entity.getHeadSha(),
                entity.getBaseSha(),
                entity.getStatus(),
                entity.getChangedFilesCount(),
                entity.getAnalyzedJavaFilesCount(),
                entity.getTotalAdditions(),
                entity.getTotalDeletions(),
                entity.getTotalCodeSmells(),
                entity.getComplexMethodsCount(),
                entity.getMaxMethodComplexity(),
                entity.getRiskScore(),
                entity.getRiskLevel(),
                entity.getRiskExplanation(),
                entity.getCommentUrl(),
                entity.getErrorMessage(),
                entity.getStartedAt(),
                entity.getCompletedAt(),
                entity.getCreatedAt()
        );
    }
}
