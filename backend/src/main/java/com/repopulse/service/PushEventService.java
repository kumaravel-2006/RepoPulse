package com.repopulse.service;

import com.repopulse.dto.CommitInfo;
import com.repopulse.dto.PushEventResponse;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.PushEvent;
import com.repopulse.repository.PushEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;

@Service
public class PushEventService {

    private final PushEventRepository pushEventRepository;
    private final JsonMapper jsonMapper;

    public PushEventService(PushEventRepository pushEventRepository) {
        this.pushEventRepository = pushEventRepository;
        this.jsonMapper = JsonMapper.builder().build();
    }

    @Transactional
    public PushEventResponse recordPushEvent(
            GitHubRepository repository,
            String refName,
            String beforeSha,
            String afterSha,
            String pusherName,
            String pusherEmail,
            List<CommitInfo> commits,
            String headCommitMessage,
            Instant pushedAt) {

        PushEvent entity = new PushEvent();
        entity.setRepository(repository);
        entity.setRefName(refName != null ? refName : "");
        entity.setBeforeSha(beforeSha);
        entity.setAfterSha(afterSha);
        entity.setPusherName(pusherName);
        entity.setPusherEmail(pusherEmail);
        entity.setCommitsCount(commits != null ? commits.size() : 0);
        entity.setHeadCommitMessage(headCommitMessage);
        entity.setPushedAt(pushedAt);
        entity.setCreatedAt(Instant.now());

        if (commits != null && !commits.isEmpty()) {
            try {
                entity.setCommitsJson(jsonMapper.writeValueAsString(commits));
            } catch (Exception ignored) {
                entity.setCommitsJson("[]");
            }
        }

        PushEvent saved = pushEventRepository.save(entity);
        return PushEventResponse.from(saved, repository.getId(), repository.getFullName(), commits);
    }

    @Transactional(readOnly = true)
    public List<PushEventResponse> getPushEvents(Long repositoryId) {
        return pushEventRepository.findByRepositoryIdOrderByCreatedAtDesc(repositoryId)
                .stream()
                .map(entity -> PushEventResponse.from(
                        entity,
                        entity.getRepository().getId(),
                        entity.getRepository().getFullName(),
                        parseCommits(entity.getCommitsJson())
                ))
                .toList();
    }

    private List<CommitInfo> parseCommits(String commitsJson) {
        if (commitsJson == null || commitsJson.isBlank()) {
            return List.of();
        }
        try {
            return jsonMapper.readValue(commitsJson, new TypeReference<List<CommitInfo>>() {});
        } catch (Exception ignored) {
            return List.of();
        }
    }
}
