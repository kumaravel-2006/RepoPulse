package com.repopulse.dto;

import com.repopulse.entity.GitHubRepository;

import java.time.Instant;

/**
 * API representation of a connected GitHub repository.
 */
public record RepositoryResponse(
        Long id,
        Long githubId,
        String name,
        String fullName,
        String cloneUrl,
        String defaultBranch,
        String ownerUsername,
        Instant createdAt,
        Instant updatedAt
) {
    public static RepositoryResponse from(GitHubRepository repo) {
        return new RepositoryResponse(
                repo.getId(),
                repo.getGithubId(),
                repo.getName(),
                repo.getFullName(),
                repo.getCloneUrl(),
                repo.getDefaultBranch(),
                repo.getUser() != null ? repo.getUser().getUsername() : null,
                repo.getCreatedAt(),
                repo.getUpdatedAt()
        );
    }
}
