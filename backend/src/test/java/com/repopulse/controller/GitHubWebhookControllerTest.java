package com.repopulse.controller;

import com.repopulse.dto.PullRequestAnalysisJob;
import com.repopulse.dto.PushEventResponse;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.PullRequestAnalysis;
import com.repopulse.exception.GlobalExceptionHandler;
import com.repopulse.kafka.PullRequestKafkaProducer;
import com.repopulse.repository.GitHubRepositoryRepository;
import com.repopulse.service.PullRequestPersistenceService;
import com.repopulse.service.PushEventService;
import com.repopulse.service.WebhookSignatureVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(GitHubWebhookController.class)
@Import(GlobalExceptionHandler.class)
class GitHubWebhookControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private WebhookSignatureVerifier signatureVerifier;

    @MockitoBean
    private GitHubRepositoryRepository repositoryRepository;

    @MockitoBean
    private PullRequestPersistenceService persistenceService;

    @MockitoBean
    private PushEventService pushEventService;

    @MockitoBean
    private PullRequestKafkaProducer kafkaProducer;

    @Test
    void webhookShouldRejectInvalidSignature() throws Exception {
        byte[] payload = "{\"zen\":\"Keep it logically awesome.\"}".getBytes(StandardCharsets.UTF_8);
        when(signatureVerifier.isValid(payload, "sha256=invalid")).thenReturn(false);

        mockMvc.perform(post("/api/webhooks/github")
                        .header("X-GitHub-Event", "ping")
                        .header("X-Hub-Signature-256", "sha256=invalid")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void webhookShouldHandlePullRequestOpenedAndQueueKafkaJob() throws Exception {
        String payload = """
                {
                  "action": "opened",
                  "repository": {
                    "id": 1001,
                    "full_name": "owner/repopulse"
                  },
                  "pull_request": {
                    "number": 17,
                    "title": "Add PR intelligence",
                    "head": {
                      "sha": "abc1234def5678",
                      "ref": "feature/pr-intel"
                    },
                    "base": {
                      "sha": "000111222333",
                      "ref": "main"
                    }
                  }
                }
                """;
        byte[] raw = payload.getBytes(StandardCharsets.UTF_8);

        GitHubRepository repo = new GitHubRepository();
        ReflectionTestUtils.setField(repo, "id", 5L);
        repo.setGithubId(1001L);
        repo.setFullName("owner/repopulse");

        PullRequestAnalysis pending = new PullRequestAnalysis();
        ReflectionTestUtils.setField(pending, "id", 88L);
        pending.setRepository(repo);
        pending.setPrNumber(17);
        pending.setPrTitle("Add PR intelligence");
        pending.setHeadSha("abc1234def5678");
        pending.setBaseSha("000111222333");
        pending.setStatus(AnalysisStatus.PENDING);

        when(signatureVerifier.isValid(any(), any())).thenReturn(true);
        when(repositoryRepository.findByGithubId(1001L)).thenReturn(Optional.of(repo));
        when(persistenceService.createPendingAnalysis(
                repo, 17, "Add PR intelligence", "abc1234def5678", "000111222333", "feature/pr-intel", "main"))
                .thenReturn(pending);

        mockMvc.perform(post("/api/webhooks/github")
                        .header("X-GitHub-Event", "pull_request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(raw))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.prAnalysisId").value(88))
                .andExpect(jsonPath("$.prNumber").value(17))
                .andExpect(jsonPath("$.status").value("PENDING"));

        verify(kafkaProducer).sendPullRequestAnalysisJob(
                new PullRequestAnalysisJob(88L, 5L, 17, "abc1234def5678")
        );
    }

    @Test
    void webhookShouldSkipDuplicateDeliveryWhenAlreadyCompleted() throws Exception {
        String payload = """
                {
                  "action": "synchronize",
                  "repository": { "id": 1001, "full_name": "owner/repopulse" },
                  "pull_request": {
                    "number": 17,
                    "title": "Add PR intelligence",
                    "head": { "sha": "abc1234def5678", "ref": "feature/pr-intel" },
                    "base": { "sha": "000111222333", "ref": "main" }
                  }
                }
                """;

        GitHubRepository repo = new GitHubRepository();
        ReflectionTestUtils.setField(repo, "id", 5L);
        repo.setFullName("owner/repopulse");

        PullRequestAnalysis completed = new PullRequestAnalysis();
        ReflectionTestUtils.setField(completed, "id", 88L);
        completed.setRepository(repo);
        completed.setPrNumber(17);
        completed.setHeadSha("abc1234def5678");
        completed.setStatus(AnalysisStatus.COMPLETED);

        when(signatureVerifier.isValid(any(), any())).thenReturn(true);
        when(repositoryRepository.findByGithubId(1001L)).thenReturn(Optional.of(repo));
        when(persistenceService.createPendingAnalysis(
                any(), anyInt(), anyString(), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(completed);

        mockMvc.perform(post("/api/webhooks/github")
                        .header("X-GitHub-Event", "pull_request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        verify(kafkaProducer, never()).sendPullRequestAnalysisJob(any());
    }

    @Test
    void signatureVerifierShouldValidateHmacSha256() throws Exception {
        WebhookSignatureVerifier verifier = new WebhookSignatureVerifier("top-secret");
        byte[] payload = "{\"action\":\"opened\"}".getBytes(StandardCharsets.UTF_8);

        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec("top-secret".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String validSignature = "sha256=" + HexFormat.of().formatHex(mac.doFinal(payload));

        assertThat(verifier.isValid(payload, validSignature)).isTrue();
        assertThat(verifier.isValid(payload, "sha256=deadbeef")).isFalse();
        assertThat(verifier.isValid(payload, null)).isFalse();
    }

    @Test
    void webhookShouldRecordPushEvent() throws Exception {
        String payload = """
                {
                  "ref": "refs/heads/main",
                  "before": "111",
                  "after": "222",
                  "repository": { "id": 1001, "full_name": "owner/repopulse" },
                  "pusher": { "name": "svkum", "email": "svkum@example.com" },
                  "head_commit": { "message": "feat: add frontend", "timestamp": "2026-11-26T10:00:00Z" },
                  "commits": [
                    { "id": "222", "message": "feat: add frontend", "timestamp": "2026-11-26T10:00:00Z", "author": { "name": "svkum" } }
                  ]
                }
                """;

        GitHubRepository repo = new GitHubRepository();
        ReflectionTestUtils.setField(repo, "id", 5L);
        repo.setGithubId(1001L);
        repo.setFullName("owner/repopulse");

        when(signatureVerifier.isValid(any(), any())).thenReturn(true);
        when(repositoryRepository.findByGithubId(1001L)).thenReturn(Optional.of(repo));
        when(pushEventService.recordPushEvent(any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PushEventResponse(
                        10L, 5L, "owner/repopulse", "refs/heads/main", "111", "222",
                        "svkum", "svkum@example.com", 1, "feat: add frontend",
                        java.util.List.of(), null, java.time.Instant.now()
                ));

        mockMvc.perform(post("/api/webhooks/github")
                        .header("X-GitHub-Event", "push")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload.getBytes(StandardCharsets.UTF_8)))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.refName").value("refs/heads/main"))
                .andExpect(jsonPath("$.commitsCount").value(1));
    }
}
