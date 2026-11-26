package com.repopulse.dto;

import com.repopulse.entity.User;

import java.time.Instant;

/**
 * Public API representation of a connected GitHub user (never exposes OAuth access tokens).
 */
public record UserResponse(
        Long id,
        Long githubId,
        String username,
        boolean githubConnected,
        Instant createdAt
) {
    public static UserResponse from(User user) {
        boolean hasToken = user.getGithubAccessToken() != null
                && !user.getGithubAccessToken().isBlank();
        return new UserResponse(
                user.getId(),
                user.getGithubId(),
                user.getUsername(),
                hasToken,
                user.getCreatedAt()
        );
    }
}
