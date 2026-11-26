package com.repopulse.service;

import com.repopulse.client.GitHubApiClient;
import com.repopulse.dto.ClaimedPullRequestAnalysis;
import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.PullRequestAnalysisJob;
import com.repopulse.dto.PullRequestChangedFile;
import com.repopulse.dto.PullRequestRiskReport;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.exception.TransientAnalysisException;
import jakarta.persistence.EntityNotFoundException;
import org.eclipse.jgit.api.errors.InvalidRemoteException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Worker service coordinating incremental Pull Request analysis:
 * atomic claim, PR head checkout, changed-file discovery, incremental analysis,
 * PR risk calculation, and GitHub PR comment posting.
 */
@Service
public class PullRequestWorkerService {

    private static final Logger logger =
            LoggerFactory.getLogger(PullRequestWorkerService.class);

    private final PullRequestPersistenceService persistenceService;
    private final GitHubApiClient gitHubApiClient;
    private final GitService gitService;
    private final IncrementalAnalysisService incrementalAnalysisService;
    private final PullRequestRiskService pullRequestRiskService;
    private final PullRequestCommentFormatter commentFormatter;
    private final Path workspaceBaseDir;
    private final String fallbackToken;

    public PullRequestWorkerService(
            PullRequestPersistenceService persistenceService,
            GitHubApiClient gitHubApiClient,
            GitService gitService,
            IncrementalAnalysisService incrementalAnalysisService,
            PullRequestRiskService pullRequestRiskService,
            PullRequestCommentFormatter commentFormatter,
            @Value("${repopulse.worker.workspace-dir:${java.io.tmpdir}/repopulse-workspaces}")
            String workspaceDir,
            @Value("${github.webhook.token:}")
            String fallbackToken) {

        this.persistenceService = persistenceService;
        this.gitHubApiClient = gitHubApiClient;
        this.gitService = gitService;
        this.incrementalAnalysisService = incrementalAnalysisService;
        this.pullRequestRiskService = pullRequestRiskService;
        this.commentFormatter = commentFormatter;
        this.workspaceBaseDir = Path.of(workspaceDir);
        this.fallbackToken = fallbackToken;
    }

    public void process(PullRequestAnalysisJob job) {
        if (job == null || job.prAnalysisId() == null || job.repositoryId() == null) {
            throw new NonRetryableAnalysisException("Invalid PR analysis job payload: " + job);
        }

        Optional<ClaimedPullRequestAnalysis> claimedOptional =
                persistenceService.tryClaimForExecution(job.prAnalysisId(), job.repositoryId());

        if (claimedOptional.isEmpty()) {
            return;
        }

        ClaimedPullRequestAnalysis claimed = claimedOptional.get();
        if (claimed.cloneUrl() == null || claimed.cloneUrl().isBlank()) {
            String message = "Repository clone URL is missing for repositoryId=" + claimed.repositoryId();
            persistenceService.markFailedIfNotTerminal(claimed.prAnalysisId(), message);
            throw new NonRetryableAnalysisException(message);
        }

        String[] ownerAndRepo = splitOwnerAndRepo(claimed.repositoryFullName());
        String owner = ownerAndRepo[0];
        String repoName = ownerAndRepo[1];
        String accessToken = resolveAccessToken(claimed.githubAccessToken());

        logger.info(
                "Starting PR analysis: prAnalysisId={}, repo={}, prNumber={}, headSha={}",
                claimed.prAnalysisId(),
                claimed.repositoryFullName(),
                claimed.prNumber(),
                claimed.headSha()
        );

        Path workspaceDir = null;
        try {
            Files.createDirectories(workspaceBaseDir);
            workspaceDir = Files.createTempDirectory(
                    workspaceBaseDir,
                    "pr-analysis-" + claimed.prAnalysisId() + "-"
            );

            String clonedPath = gitService.clonePullRequestHead(
                    claimed.cloneUrl(),
                    workspaceDir.toString(),
                    claimed.prNumber(),
                    claimed.headSha(),
                    accessToken
            );
            Path repoPath = Path.of(clonedPath);

            List<PullRequestChangedFile> changedFiles = fetchChangedFiles(
                    accessToken,
                    owner,
                    repoName,
                    claimed,
                    clonedPath
            );

            List<JavaFileAnalysis> fileAnalyses =
                    incrementalAnalysisService.analyzeChangedFiles(repoPath, changedFiles);

            PullRequestRiskReport report =
                    pullRequestRiskService.calculateRisk(changedFiles, fileAnalyses);

            String commentUrl = postCommentIfAuthorized(
                    accessToken,
                    owner,
                    repoName,
                    claimed,
                    report
            );

            persistenceService.completeAnalysis(claimed.prAnalysisId(), report, commentUrl);

            logger.info(
                    "Completed PR analysis: prAnalysisId={}, repo={}, prNumber={}, riskScore={}, riskLevel={}",
                    claimed.prAnalysisId(),
                    claimed.repositoryFullName(),
                    claimed.prNumber(),
                    report.riskScore(),
                    report.riskLevel()
            );
        } catch (Exception ex) {
            handleFailure(claimed, ex);
        } finally {
            cleanupWorkspace(workspaceDir, claimed.prAnalysisId());
        }
    }

    private List<PullRequestChangedFile> fetchChangedFiles(
            String accessToken,
            String owner,
            String repoName,
            ClaimedPullRequestAnalysis claimed,
            String clonedPath) throws Exception {

        if (accessToken != null && !accessToken.isBlank()) {
            try {
                List<PullRequestChangedFile> apiFiles = gitHubApiClient.getPullRequestFiles(
                        accessToken,
                        owner,
                        repoName,
                        claimed.prNumber()
                );
                if (!apiFiles.isEmpty()) {
                    return apiFiles;
                }
            } catch (Exception ex) {
                if (claimed.baseSha() == null || claimed.baseSha().isBlank()) {
                    throw ex;
                }
                logger.warn(
                        "GitHub PR files API failed for {}#{}; falling back to local Git diff: {}",
                        claimed.repositoryFullName(),
                        claimed.prNumber(),
                        ex.getMessage()
                );
            }
        }

        if (claimed.baseSha() != null && !claimed.baseSha().isBlank()
                && claimed.headSha() != null && !claimed.headSha().isBlank()) {
            return gitService.readChangedFiles(clonedPath, claimed.baseSha(), claimed.headSha());
        }

        return gitHubApiClient.getPullRequestFiles(
                accessToken,
                owner,
                repoName,
                claimed.prNumber()
        );
    }

    private String postCommentIfAuthorized(
            String accessToken,
            String owner,
            String repoName,
            ClaimedPullRequestAnalysis claimed,
            PullRequestRiskReport report) {

        if (accessToken == null || accessToken.isBlank()) {
            logger.warn(
                    "No GitHub access token available for {} PR #{}; skipping PR comment posting",
                    claimed.repositoryFullName(),
                    claimed.prNumber()
            );
            return null;
        }

        String commentBody = commentFormatter.format(
                claimed.repositoryFullName(),
                claimed.prNumber(),
                claimed.headSha(),
                report
        );

        return gitHubApiClient.upsertPullRequestComment(
                accessToken,
                owner,
                repoName,
                claimed.prNumber(),
                commentBody,
                PullRequestCommentFormatter.COMMENT_MARKER
        );
    }

    private String resolveAccessToken(String userToken) {
        if (userToken != null && !userToken.isBlank()) {
            return userToken;
        }
        return (fallbackToken != null && !fallbackToken.isBlank()) ? fallbackToken : null;
    }

    private String[] splitOwnerAndRepo(String fullName) {
        if (fullName == null || !fullName.contains("/")) {
            throw new NonRetryableAnalysisException("Invalid repository fullName: " + fullName);
        }
        String[] parts = fullName.split("/", 2);
        if (parts[0].isBlank() || parts[1].isBlank()) {
            throw new NonRetryableAnalysisException("Invalid repository fullName: " + fullName);
        }
        return parts;
    }

    private void handleFailure(ClaimedPullRequestAnalysis claimed, Exception ex) {
        String message = buildErrorMessage(ex);
        if (isPermanentFailure(ex)) {
            logger.error(
                    "Permanent failure during PR analysis prAnalysisId={}: {}",
                    claimed.prAnalysisId(),
                    message,
                    ex
            );
            persistenceService.markFailedIfNotTerminal(claimed.prAnalysisId(), message);
            if (ex instanceof NonRetryableAnalysisException nonRetryable) {
                throw nonRetryable;
            }
            throw new NonRetryableAnalysisException(message, ex);
        }

        logger.warn(
                "Transient failure during PR analysis prAnalysisId={} (releasing for retry): {}",
                claimed.prAnalysisId(),
                message,
                ex
        );
        persistenceService.releaseForRetry(claimed.prAnalysisId(), message);
        throw new TransientAnalysisException(message, ex);
    }

    private boolean isPermanentFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof NonRetryableAnalysisException
                    || current instanceof InvalidRemoteException
                    || current instanceof IllegalArgumentException
                    || current instanceof IllegalStateException
                    || current instanceof EntityNotFoundException
                    || current instanceof ResourceNotFoundException
                    || (current instanceof HttpClientErrorException httpEx
                    && httpEx.getStatusCode().value() != 429)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private String buildErrorMessage(Throwable throwable) {
        String message = throwable.getMessage();
        if (message == null || message.isBlank()) {
            return throwable.getClass().getSimpleName();
        }
        return throwable.getClass().getSimpleName() + ": " + message;
    }

    private void cleanupWorkspace(Path workspaceDir, Long prAnalysisId) {
        if (workspaceDir == null || !Files.exists(workspaceDir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(workspaceDir)) {
            paths.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            path.toFile().setWritable(true);
                            Files.deleteIfExists(path);
                        } catch (IOException e) {
                            logger.debug(
                                    "Failed to delete temp path {} for prAnalysisId={}: {}",
                                    path,
                                    prAnalysisId,
                                    e.getMessage()
                            );
                        }
                    });
        } catch (IOException e) {
            logger.warn(
                    "Failed to clean up workspace {} for prAnalysisId={}: {}",
                    workspaceDir,
                    prAnalysisId,
                    e.getMessage()
            );
        }
    }
}
