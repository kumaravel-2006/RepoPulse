package com.repopulse.dto;

import com.repopulse.entity.PushEvent;

import java.time.Instant;
import java.util.List;

/**
 * API representation of a recorded GitHub push webhook event.
 */
public record PushEventResponse(
        Long id,
        Long repositoryId,
        String repositoryFullName,
        String refName,
        String beforeSha,
        String afterSha,
        String pusherName,
        String pusherEmail,
        int commitsCount,
        String headCommitMessage,
        List<CommitInfo> commits,
        Instant pushedAt,
        Instant createdAt
) {
    public static PushEventResponse from(
            PushEvent entity,
            Long repositoryId,
            String repositoryFullName,
            List<CommitInfo> commits) {

        return new PushEventResponse(
                entity.getId(),
                repositoryId,
                repositoryFullName,
                entity.getRefName(),
                entity.getBeforeSha(),
                entity.getAfterSha(),
                entity.getPusherName(),
                entity.getPusherEmail(),
                entity.getCommitsCount(),
                entity.getHeadCommitMessage(),
                commits != null ? commits : List.of(),
                entity.getPushedAt(),
                entity.getCreatedAt()
        );
    }
}
