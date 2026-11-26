package com.repopulse.dto;

/**
 * Immutable snapshot of a claimed Pull Request analysis job for worker execution.
 */
public record ClaimedPullRequestAnalysis(
        Long prAnalysisId,
        Long repositoryId,
        String repositoryFullName,
        String cloneUrl,
        String githubAccessToken,
        int prNumber,
        String prTitle,
        String headSha,
        String baseSha
) {}
