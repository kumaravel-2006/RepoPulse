package com.repopulse.controller;

import com.repopulse.dto.CommitInfo;
import com.repopulse.dto.PullRequestAnalysisJob;
import com.repopulse.dto.PullRequestAnalysisResponse;
import com.repopulse.dto.PushEventResponse;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.PullRequestAnalysis;
import com.repopulse.kafka.PullRequestKafkaProducer;
import com.repopulse.repository.GitHubRepositoryRepository;
import com.repopulse.service.PullRequestPersistenceService;
import com.repopulse.service.PushEventService;
import com.repopulse.service.WebhookSignatureVerifier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@RestController
@RequestMapping("/api/webhooks")
public class GitHubWebhookController {

    private static final Logger logger =
            LoggerFactory.getLogger(GitHubWebhookController.class);

    private static final Set<String> SUPPORTED_PR_ACTIONS = Set.of(
            "opened",
            "synchronize",
            "reopened"
    );

    private final WebhookSignatureVerifier signatureVerifier;
    private final GitHubRepositoryRepository repositoryRepository;
    private final PullRequestPersistenceService persistenceService;
    private final PushEventService pushEventService;
    private final PullRequestKafkaProducer kafkaProducer;
    private final JsonMapper jsonMapper;

    public GitHubWebhookController(
            WebhookSignatureVerifier signatureVerifier,
            GitHubRepositoryRepository repositoryRepository,
            PullRequestPersistenceService persistenceService,
            PushEventService pushEventService,
            PullRequestKafkaProducer kafkaProducer) {

        this.signatureVerifier = signatureVerifier;
        this.repositoryRepository = repositoryRepository;
        this.persistenceService = persistenceService;
        this.pushEventService = pushEventService;
        this.kafkaProducer = kafkaProducer;
        this.jsonMapper = JsonMapper.builder().build();
    }

    @PostMapping("/github")
    public ResponseEntity<?> handleGitHubWebhook(
            @RequestBody byte[] rawPayload,
            @RequestHeader(value = "X-GitHub-Event", required = false) String event,
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestHeader(value = "X-GitHub-Delivery", required = false) String deliveryId) {

        if (!signatureVerifier.isValid(rawPayload, signature)) {
            logger.warn("Rejected GitHub webhook delivery={} due to invalid signature", deliveryId);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Invalid webhook signature"));
        }

        if ("ping".equalsIgnoreCase(event)) {
            return ResponseEntity.ok(Map.of("status", "ok", "event", "ping"));
        }

        if ("push".equalsIgnoreCase(event)) {
            return handlePushEvent(rawPayload);
        }

        if (!"pull_request".equalsIgnoreCase(event)) {
            return ResponseEntity.ok(Map.of("status", "ignored", "reason", "Unsupported event: " + event));
        }

        JsonNode root = jsonMapper.readTree(rawPayload);
        String action = root.path("action").asString("");
        if (!SUPPORTED_PR_ACTIONS.contains(action)) {
            return ResponseEntity.ok(Map.of("status", "ignored", "reason", "Unsupported PR action: " + action));
        }

        JsonNode repoNode = root.path("repository");
        JsonNode prNode = root.path("pull_request");
        JsonNode headNode = prNode.path("head");
        JsonNode baseNode = prNode.path("base");

        long githubRepoId = repoNode.path("id").asLong(-1L);
        int prNumber = prNode.path("number").asInt(-1);
        String headSha = headNode.path("sha").asString("");

        if (githubRepoId <= 0 || prNumber <= 0 || headSha.isBlank()) {
            throw new IllegalArgumentException("Webhook payload missing repository.id, pull_request.number, or head.sha");
        }

        Optional<GitHubRepository> repoOpt = repositoryRepository.findByGithubId(githubRepoId);
        if (repoOpt.isEmpty()) {
            logger.info(
                    "Ignoring PR webhook for unregistered GitHub repository id={} (fullName={})",
                    githubRepoId,
                    repoNode.path("full_name").asString("")
            );
            return ResponseEntity.accepted().body(Map.of(
                    "status", "ignored",
                    "reason", "Repository is not registered in RepoPulse"
            ));
        }

        GitHubRepository repository = repoOpt.get();
        String prTitle = prNode.path("title").asString("");
        String baseSha = baseNode.path("sha").asString(null);
        String headRef = headNode.path("ref").asString(null);
        String baseRef = baseNode.path("ref").asString(null);

        PullRequestAnalysis analysis = persistenceService.createPendingAnalysis(
                repository,
                prNumber,
                prTitle,
                headSha,
                baseSha,
                headRef,
                baseRef
        );

        if (analysis.getStatus() == AnalysisStatus.PENDING) {
            try {
                kafkaProducer.sendPullRequestAnalysisJob(new PullRequestAnalysisJob(
                        analysis.getId(),
                        repository.getId(),
                        prNumber,
                        headSha
                ));
            } catch (RuntimeException ex) {
                persistenceService.markFailedIfNotTerminal(
                        analysis.getId(),
                        "Failed to enqueue PR analysis job: " + ex.getMessage()
                );
                throw ex;
            }
        }

        return ResponseEntity.accepted().body(
                PullRequestAnalysisResponse.from(
                        analysis,
                        repository.getId(),
                        repository.getFullName()
                )
        );
    }

    private ResponseEntity<?> handlePushEvent(byte[] rawPayload) {
        JsonNode root = jsonMapper.readTree(rawPayload);
        JsonNode repoNode = root.path("repository");
        long githubRepoId = repoNode.path("id").asLong(-1L);
        String afterSha = root.path("after").asString("");

        if (githubRepoId <= 0 || afterSha.isBlank()) {
            throw new IllegalArgumentException("Push webhook payload missing repository.id or after SHA");
        }

        Optional<GitHubRepository> repoOpt = repositoryRepository.findByGithubId(githubRepoId);
        if (repoOpt.isEmpty()) {
            return ResponseEntity.accepted().body(Map.of(
                    "status", "ignored",
                    "reason", "Repository is not registered in RepoPulse"
            ));
        }

        GitHubRepository repository = repoOpt.get();
        String refName = root.path("ref").asString("");
        String beforeSha = root.path("before").asString(null);
        String pusherName = root.path("pusher").path("name").asString(null);
        String pusherEmail = root.path("pusher").path("email").asString(null);
        String headCommitMessage = root.path("head_commit").path("message").asString(null);
        Instant pushedAt = parseInstant(root.path("head_commit").path("timestamp").asString(null));

        List<CommitInfo> commits = new ArrayList<>();
        JsonNode commitsNode = root.path("commits");
        if (commitsNode.isArray()) {
            for (JsonNode c : commitsNode) {
                commits.add(new CommitInfo(
                        c.path("id").asString(""),
                        c.path("author").path("name").asString("Unknown"),
                        c.path("message").asString(""),
                        parseInstant(c.path("timestamp").asString(null))
                ));
            }
        }

        PushEventResponse saved = pushEventService.recordPushEvent(
                repository,
                refName,
                beforeSha,
                afterSha,
                pusherName,
                pusherEmail,
                commits,
                headCommitMessage,
                pushedAt
        );

        return ResponseEntity.accepted().body(saved);
    }

    private Instant parseInstant(String timestamp) {
        if (timestamp == null || timestamp.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(timestamp);
        } catch (Exception ignored) {
            return null;
        }
    }
}
