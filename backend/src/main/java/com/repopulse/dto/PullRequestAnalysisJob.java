package com.repopulse.dto;

/**
 * Kafka job payload representing an incremental Pull Request analysis task.
 */
public record PullRequestAnalysisJob(
        Long prAnalysisId,
        Long repositoryId,
        int prNumber,
        String headSha
) {}
