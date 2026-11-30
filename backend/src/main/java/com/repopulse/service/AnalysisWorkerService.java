package com.repopulse.service;

import com.repopulse.dto.AnalysisJob;
import com.repopulse.dto.ClaimedAnalysis;
import com.repopulse.dto.JavaRepositoryAnalysis;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.exception.TransientAnalysisException;
import jakarta.persistence.EntityNotFoundException;
import org.eclipse.jgit.api.errors.InvalidRemoteException;
import org.eclipse.jgit.api.errors.NoHeadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Worker service coordinating idempotent claim, isolated Git clone, static/history analysis,
 * lifecycle persistence, and failure classification for background Kafka analysis jobs.
 */
@Service
public class AnalysisWorkerService {

    private static final Logger logger =
            LoggerFactory.getLogger(AnalysisWorkerService.class);

    private final AnalysisPersistenceService analysisPersistenceService;
    private final GitService gitService;
    private final JavaRepositoryAnalysisService javaRepositoryAnalysisService;
    private final Path workspaceBaseDir;
    private final String fallbackToken;

    public AnalysisWorkerService(
            AnalysisPersistenceService analysisPersistenceService,
            GitService gitService,
            JavaRepositoryAnalysisService javaRepositoryAnalysisService,
            String workspaceDir) {
        this(
                analysisPersistenceService,
                gitService,
                javaRepositoryAnalysisService,
                workspaceDir,
                ""
        );
    }

    @Autowired
    public AnalysisWorkerService(
            AnalysisPersistenceService analysisPersistenceService,
            GitService gitService,
            JavaRepositoryAnalysisService javaRepositoryAnalysisService,
            @Value("${repopulse.worker.workspace-dir:${java.io.tmpdir}/repopulse-workspaces}")
            String workspaceDir,
            @Value("${github.webhook.token:}")
            String fallbackToken) {

        this.analysisPersistenceService = analysisPersistenceService;
        this.gitService = gitService;
        this.javaRepositoryAnalysisService = javaRepositoryAnalysisService;
        this.workspaceBaseDir = Path.of(workspaceDir);
        this.fallbackToken = fallbackToken;
    }

    public void process(AnalysisJob job) {
        if (job == null || job.analysisId() == null || job.repositoryId() == null) {
            throw new NonRetryableAnalysisException(
                    "Invalid analysis job payload: " + job
            );
        }

        Optional<ClaimedAnalysis> claimedOptional =
                analysisPersistenceService.tryClaimForExecution(
                        job.analysisId(),
                        job.repositoryId()
                );

        if (claimedOptional.isEmpty()) {
            return;
        }

        ClaimedAnalysis claimed = claimedOptional.get();
        if (claimed.cloneUrl() == null || claimed.cloneUrl().isBlank()) {
            String message = "Repository clone URL is missing for repositoryId="
                    + claimed.repositoryId();
            analysisPersistenceService.markFailedIfNotTerminal(claimed.analysisId(), message);
            throw new NonRetryableAnalysisException(message);
        }

        logger.info(
                "Starting analysis execution: analysisId={}, repositoryId={}, repository={}",
                claimed.analysisId(),
                claimed.repositoryId(),
                claimed.repositoryFullName()
        );

        Path workspaceDir = null;
        try {
            Files.createDirectories(workspaceBaseDir);
            workspaceDir = Files.createTempDirectory(
                    workspaceBaseDir,
                    "analysis-" + claimed.analysisId() + "-"
            );

            String accessToken = resolveAccessToken(claimed.githubAccessToken());
            String clonedPath = gitService.cloneRepository(
                    claimed.cloneUrl(),
                    workspaceDir.toString(),
                    accessToken
            );

            JavaRepositoryAnalysis result = javaRepositoryAnalysisService.analyzeRepository(
                    Path.of(clonedPath),
                    claimed.repositoryFullName()
            );

            analysisPersistenceService.completeAnalysis(
                    claimed.analysisId(),
                    result
            );

            logger.info(
                    "Completed analysis execution: analysisId={}, repositoryId={}, riskScore={}",
                    claimed.analysisId(),
                    claimed.repositoryId(),
                    result.riskScore() != null ? result.riskScore().score() : null
            );
        } catch (Exception ex) {
            handleExecutionFailure(claimed, ex);
        } finally {
            cleanupWorkspace(workspaceDir, claimed.analysisId());
        }
    }

    private void handleExecutionFailure(ClaimedAnalysis claimed, Exception ex) {
        String message = buildErrorMessage(ex);

        if (isPermanentFailure(ex)) {
            logger.error(
                    "Permanent failure during analysisId={}, repositoryId={}: {}",
                    claimed.analysisId(),
                    claimed.repositoryId(),
                    message,
                    ex
            );
            analysisPersistenceService.markFailedIfNotTerminal(claimed.analysisId(), message);
            if (ex instanceof NonRetryableAnalysisException nonRetryable) {
                throw nonRetryable;
            }
            throw new NonRetryableAnalysisException(message, ex);
        }

        logger.warn(
                "Transient failure during analysisId={}, repositoryId={} (releasing for retry): {}",
                claimed.analysisId(),
                claimed.repositoryId(),
                message,
                ex
        );
        analysisPersistenceService.releaseForRetry(claimed.analysisId(), message);
        throw new TransientAnalysisException(message, ex);
    }

    private boolean isPermanentFailure(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof NonRetryableAnalysisException
                    || current instanceof InvalidRemoteException
                    || current instanceof NoHeadException
                    || current instanceof IllegalArgumentException
                    || current instanceof IllegalStateException
                    || current instanceof EntityNotFoundException
                    || current instanceof ResourceNotFoundException) {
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

    private String resolveAccessToken(String userToken) {
        if (userToken != null && !userToken.isBlank()) {
            return userToken;
        }
        return (fallbackToken != null && !fallbackToken.isBlank()) ? fallbackToken : null;
    }

    private void cleanupWorkspace(Path workspaceDir, Long analysisId) {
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
                                    "Failed to delete temporary path {} for analysisId={}: {}",
                                    path,
                                    analysisId,
                                    e.getMessage()
                            );
                        }
                    });
        } catch (IOException e) {
            logger.warn(
                    "Failed to clean up workspace {} for analysisId={}: {}",
                    workspaceDir,
                    analysisId,
                    e.getMessage()
            );
        }
    }
}
