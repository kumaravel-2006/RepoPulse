package com.repopulse.service;

import com.repopulse.dto.ClaimedPullRequestAnalysis;
import com.repopulse.dto.PullRequestRiskReport;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.PullRequestAnalysis;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.PullRequestAnalysisRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class PullRequestPersistenceService {

    private static final Logger logger =
            LoggerFactory.getLogger(PullRequestPersistenceService.class);

    private static final int MAX_ERROR_MESSAGE_LENGTH = 2000;

    private final PullRequestAnalysisRepository repository;

    public PullRequestPersistenceService(PullRequestAnalysisRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public PullRequestAnalysis createPendingAnalysis(
            GitHubRepository gitHubRepository,
            int prNumber,
            String prTitle,
            String headSha,
            String baseSha,
            String headRef,
            String baseRef) {

        Optional<PullRequestAnalysis> existing = repository
                .findFirstByRepositoryIdAndPrNumberAndHeadShaOrderByIdDesc(
                        gitHubRepository.getId(),
                        prNumber,
                        headSha
                );

        if (existing.isPresent() && existing.get().getStatus() != AnalysisStatus.FAILED) {
            logger.info(
                    "Reusing existing PR analysis record: prAnalysisId={}, repoId={}, prNumber={}, headSha={}, status={}",
                    existing.get().getId(),
                    gitHubRepository.getId(),
                    prNumber,
                    headSha,
                    existing.get().getStatus()
            );
            return existing.get();
        }

        PullRequestAnalysis entity = new PullRequestAnalysis();
        entity.setRepository(gitHubRepository);
        entity.setPrNumber(prNumber);
        entity.setPrTitle(truncate(prTitle, 500));
        entity.setHeadSha(truncate(headSha, 64));
        entity.setBaseSha(truncate(baseSha, 64));
        entity.setHeadRef(truncate(headRef, 255));
        entity.setBaseRef(truncate(baseRef, 255));
        entity.setStatus(AnalysisStatus.PENDING);
        entity.setCreatedAt(Instant.now());

        return repository.save(entity);
    }

    @Transactional(noRollbackFor = NonRetryableAnalysisException.class)
    public Optional<ClaimedPullRequestAnalysis> tryClaimForExecution(
            Long prAnalysisId,
            Long expectedRepositoryId) {

        int updated = repository.claimPendingAnalysis(prAnalysisId, Instant.now());
        if (updated == 0) {
            PullRequestAnalysis existing = repository.findById(prAnalysisId)
                    .orElseThrow(() -> new NonRetryableAnalysisException(
                            "PR analysis record not found for id=" + prAnalysisId
                    ));
            logger.info(
                    "Skipping duplicate or non-claimable PR analysis job: prAnalysisId={}, status={}",
                    prAnalysisId,
                    existing.getStatus()
            );
            return Optional.empty();
        }

        PullRequestAnalysis claimed = repository.findWithRepositoryAndUserById(prAnalysisId)
                .orElseThrow(() -> new NonRetryableAnalysisException(
                        "Claimed PR analysis record disappeared for id=" + prAnalysisId
                ));

        GitHubRepository repo = claimed.getRepository();
        if (expectedRepositoryId != null && !expectedRepositoryId.equals(repo.getId())) {
            String message = "Repository mismatch for prAnalysisId=" + prAnalysisId
                    + ": expected=" + expectedRepositoryId
                    + ", actual=" + repo.getId();
            repository.markFailedIfNotTerminal(prAnalysisId, Instant.now(), message);
            throw new NonRetryableAnalysisException(message);
        }

        return Optional.of(new ClaimedPullRequestAnalysis(
                claimed.getId(),
                repo.getId(),
                repo.getFullName(),
                repo.getCloneUrl(),
                repo.getUser() != null ? repo.getUser().getGithubAccessToken() : null,
                claimed.getPrNumber(),
                claimed.getPrTitle(),
                claimed.getHeadSha(),
                claimed.getBaseSha()
        ));
    }

    @Transactional
    public void completeAnalysis(
            Long prAnalysisId,
            PullRequestRiskReport report,
            String commentUrl) {

        PullRequestAnalysis entity = repository.findById(prAnalysisId)
                .orElseThrow(() -> new NonRetryableAnalysisException(
                        "Cannot complete missing PR analysis id=" + prAnalysisId
                ));

        if (entity.getStatus() != AnalysisStatus.RUNNING) {
            throw new IllegalStateException(
                    "Cannot transition PR analysis " + prAnalysisId
                            + " from " + entity.getStatus() + " to COMPLETED"
            );
        }

        entity.setStatus(AnalysisStatus.COMPLETED);
        entity.setCompletedAt(Instant.now());
        entity.setErrorMessage(null);
        entity.setChangedFilesCount(report.changedFilesCount());
        entity.setAnalyzedJavaFilesCount(report.analyzedJavaFilesCount());
        entity.setTotalAdditions(report.totalAdditions());
        entity.setTotalDeletions(report.totalDeletions());
        entity.setTotalCodeSmells(report.totalCodeSmells());
        entity.setComplexMethodsCount(report.complexMethodsCount());
        entity.setMaxMethodComplexity(report.maxMethodComplexity());
        entity.setRiskScore(BigDecimal.valueOf(report.riskScore()));
        entity.setRiskLevel(report.riskLevel());
        entity.setRiskExplanation(report.explanation());
        entity.setCommentUrl(commentUrl);

        repository.save(entity);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseForRetry(Long prAnalysisId, String errorMessage) {
        repository.releaseRunningToPending(prAnalysisId, normalizeErrorMessage(errorMessage));
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int markFailedIfNotTerminal(Long prAnalysisId, String errorMessage) {
        return repository.markFailedIfNotTerminal(
                prAnalysisId,
                Instant.now(),
                normalizeErrorMessage(errorMessage)
        );
    }

    @Transactional(readOnly = true)
    public PullRequestAnalysis getAnalysis(Long prAnalysisId) {
        return repository.findWithRepositoryAndUserById(prAnalysisId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Pull request analysis not found: " + prAnalysisId
                ));
    }

    @Transactional(readOnly = true)
    public List<PullRequestAnalysis> getAnalysesForPullRequest(Long repositoryId, int prNumber) {
        return repository.findByRepositoryIdAndPrNumberOrderByIdDesc(repositoryId, prNumber);
    }

    @Transactional(readOnly = true)
    public List<PullRequestAnalysis> getAnalysesForRepository(Long repositoryId) {
        return repository.findByRepositoryIdOrderByIdDesc(repositoryId);
    }

    private String normalizeErrorMessage(String errorMessage) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return "PR analysis failed with an unknown error";
        }
        String trimmed = errorMessage.trim();
        if (trimmed.length() <= MAX_ERROR_MESSAGE_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, MAX_ERROR_MESSAGE_LENGTH - 3) + "...";
    }

    private String truncate(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, maxLength);
    }
}
