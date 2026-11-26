package com.repopulse.dto;

import com.repopulse.entity.Analysis;
import com.repopulse.entity.AnalysisStatus;

import java.time.Instant;

/**
 * Lightweight status representation for polling background analysis progress.
 */
public record AnalysisStatusResponse(
        Long analysisId,
        Long repositoryId,
        String repositoryFullName,
        AnalysisStatus status,
        Instant startedAt,
        Instant completedAt,
        String errorMessage
) {
    public static AnalysisStatusResponse from(
            Analysis analysis,
            Long repositoryId,
            String repositoryFullName) {

        return new AnalysisStatusResponse(
                analysis.getId(),
                repositoryId,
                repositoryFullName,
                analysis.getStatus(),
                analysis.getStartedAt(),
                analysis.getCompletedAt(),
                analysis.getErrorMessage()
        );
    }
}
