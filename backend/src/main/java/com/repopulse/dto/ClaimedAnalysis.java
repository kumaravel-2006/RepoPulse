package com.repopulse.dto;

/**
 * Immutable snapshot of an analysis job claimed by a worker for execution.
 */
public record ClaimedAnalysis(
        Long analysisId,
        Long repositoryId,
        String repositoryFullName,
        String cloneUrl,
        String githubAccessToken
) {
    public ClaimedAnalysis(
            Long analysisId,
            Long repositoryId,
            String repositoryFullName,
            String cloneUrl) {
        this(analysisId, repositoryId, repositoryFullName, cloneUrl, null);
    }
}
