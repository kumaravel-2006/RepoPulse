package com.repopulse.service;

import com.repopulse.dto.AnalysisDetails;
import com.repopulse.dto.ClaimedAnalysis;
import com.repopulse.dto.JavaRepositoryAnalysis;
import com.repopulse.dto.RiskScore;
import com.repopulse.entity.Analysis;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.AnalysisRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class AnalysisPersistenceService {

    private static final Logger logger =
            LoggerFactory.getLogger(AnalysisPersistenceService.class);

    private static final int MAX_ERROR_MESSAGE_LENGTH = 2000;

    private final AnalysisRepository analysisRepository;
    private final JsonMapper jsonMapper;

    public AnalysisPersistenceService(
            AnalysisRepository analysisRepository) {

        this.analysisRepository = analysisRepository;
        this.jsonMapper = JsonMapper.builder().build();
    }

    @Transactional
    public Analysis createPendingAnalysis(
            GitHubRepository repository) {

        Analysis analysis = new Analysis();

        analysis.setRepository(repository);
        analysis.setStatus(AnalysisStatus.PENDING);
        analysis.setStartedAt(null);
        analysis.setCompletedAt(null);
        analysis.setErrorMessage(null);

        return analysisRepository.save(analysis);
    }

    /**
     * Atomically claims a PENDING analysis for execution. Returns empty when the
     * analysis is already RUNNING, COMPLETED, or FAILED so duplicate messages are skipped.
     */
    @Transactional(noRollbackFor = NonRetryableAnalysisException.class)
    public Optional<ClaimedAnalysis> tryClaimForExecution(
            Long analysisId,
            Long expectedRepositoryId) {

        int updatedRows = analysisRepository.claimPendingAnalysis(
                analysisId,
                Instant.now()
        );

        if (updatedRows == 0) {
            Analysis existing = analysisRepository.findById(analysisId)
                    .orElseThrow(() -> new NonRetryableAnalysisException(
                            "Analysis record not found for id=" + analysisId
                    ));

            logger.info(
                    "Skipping duplicate or non-claimable analysis job: analysisId={}, currentStatus={}",
                    analysisId,
                    existing.getStatus()
            );
            return Optional.empty();
        }

        Analysis claimed = analysisRepository.findWithRepositoryById(analysisId)
                .orElseThrow(() -> new NonRetryableAnalysisException(
                        "Claimed analysis record disappeared for id=" + analysisId
                ));

        GitHubRepository repository = claimed.getRepository();
        if (expectedRepositoryId != null && !expectedRepositoryId.equals(repository.getId())) {
            String mismatchMessage = "Repository mismatch for analysisId=" + analysisId
                    + ": expected=" + expectedRepositoryId
                    + ", actual=" + repository.getId();
            analysisRepository.markFailedIfNotTerminal(
                    analysisId,
                    Instant.now(),
                    mismatchMessage
            );
            throw new NonRetryableAnalysisException(mismatchMessage);
        }

        return Optional.of(new ClaimedAnalysis(
                claimed.getId(),
                repository.getId(),
                repository.getFullName(),
                repository.getCloneUrl(),
                repository.getUser() != null ? repository.getUser().getGithubAccessToken() : null
        ));
    }

    @Transactional
    public void markRunning(Analysis analysis) {
        if (analysis.getStatus() != AnalysisStatus.PENDING) {
            throw new IllegalStateException(
                    "Cannot transition analysis " + analysis.getId()
                            + " from " + analysis.getStatus() + " to RUNNING"
            );
        }

        analysis.setStatus(AnalysisStatus.RUNNING);
        analysis.setStartedAt(Instant.now());
        analysis.setCompletedAt(null);
        analysis.setErrorMessage(null);

        analysisRepository.save(analysis);
    }

    @Transactional
    public void markCompleted(
            Analysis analysis,
            JavaRepositoryAnalysis result) {

        if (analysis.getStatus() != AnalysisStatus.RUNNING) {
            throw new IllegalStateException(
                    "Cannot transition analysis " + analysis.getId()
                            + " from " + analysis.getStatus() + " to COMPLETED"
            );
        }

        analysis.setStatus(AnalysisStatus.COMPLETED);
        analysis.setCompletedAt(Instant.now());
        analysis.setErrorMessage(null);

        setMetrics(analysis, result);

        analysisRepository.save(analysis);
    }

    @Transactional
    public void completeAnalysis(
            Long analysisId,
            JavaRepositoryAnalysis result) {

        Analysis analysis = analysisRepository.findById(analysisId)
                .orElseThrow(() -> new NonRetryableAnalysisException(
                        "Cannot complete missing analysis id=" + analysisId
                ));

        markCompleted(analysis, result);
    }

    @Transactional
    public void markFailed(
            Analysis analysis,
            String errorMessage) {

        if (analysis.getStatus() == AnalysisStatus.COMPLETED
                || analysis.getStatus() == AnalysisStatus.FAILED) {
            throw new IllegalStateException(
                    "Cannot transition analysis " + analysis.getId()
                            + " from terminal status " + analysis.getStatus() + " to FAILED"
            );
        }

        analysis.setStatus(AnalysisStatus.FAILED);
        analysis.setCompletedAt(Instant.now());
        analysis.setErrorMessage(normalizeErrorMessage(errorMessage));

        analysisRepository.save(analysis);
    }

    /**
     * Releases a RUNNING analysis back to PENDING before throwing a transient failure for retry.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void releaseForRetry(
            Long analysisId,
            String errorMessage) {

        int updatedRows = analysisRepository.releaseRunningToPending(
                analysisId,
                normalizeErrorMessage(errorMessage)
        );
        if (updatedRows == 0) {
            logger.warn(
                    "Could not release analysisId={} back to PENDING for retry; status may have already changed",
                    analysisId
            );
        }
    }

    /**
     * Marks a non-terminal analysis as FAILED in an isolated transaction so failure state is preserved
     * even when caller transactions roll back or retries are exhausted.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int markFailedIfNotTerminal(
            Long analysisId,
            String errorMessage) {

        return analysisRepository.markFailedIfNotTerminal(
                analysisId,
                Instant.now(),
                normalizeErrorMessage(errorMessage)
        );
    }

    @Transactional(readOnly = true)
    public Analysis getAnalysisWithRepository(Long analysisId) {
        return analysisRepository.findWithRepositoryById(analysisId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Analysis not found: " + analysisId
                ));
    }

    @Transactional(readOnly = true)
    public List<Analysis> getAnalysesForRepository(Long repositoryId) {
        return analysisRepository.findByRepositoryIdOrderByIdDesc(repositoryId);
    }

    @Transactional(readOnly = true)
    public List<Analysis> getAnalysesForRepository(Long repositoryId, AnalysisStatus status) {
        if (status == null) {
            return analysisRepository.findByRepositoryIdOrderByIdDesc(repositoryId);
        }
        return analysisRepository.findByRepositoryIdAndStatusOrderByIdDesc(repositoryId, status);
    }

    @Transactional(readOnly = true)
    public Analysis getLatestAnalysisForRepository(Long repositoryId) {
        return analysisRepository.findFirstByRepositoryIdOrderByIdDesc(repositoryId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "No analyses found for repository: " + repositoryId
                ));
    }

    @Transactional(readOnly = true)
    public List<Analysis> getAnalyses(AnalysisStatus status) {
        if (status == null) {
            return analysisRepository.findAllWithRepositoryOrderByIdDesc();
        }
        return analysisRepository.findByStatusWithRepositoryOrderByIdDesc(status);
    }

    private String normalizeErrorMessage(String errorMessage) {
        if (errorMessage == null || errorMessage.isBlank()) {
            return "Analysis failed with an unknown error";
        }
        String trimmed = errorMessage.trim();
        if (trimmed.length() <= MAX_ERROR_MESSAGE_LENGTH) {
            return trimmed;
        }
        return trimmed.substring(0, MAX_ERROR_MESSAGE_LENGTH - 3) + "...";
    }

    private void setMetrics(
            Analysis analysis,
            JavaRepositoryAnalysis result) {

        analysis.setTotalFiles(result.totalFiles());
        analysis.setAnalyzedFiles(result.analyzedFiles());
        analysis.setFailedFiles(result.failedFiles());
        analysis.setTotalLinesOfCode(result.totalLinesOfCode());

        analysis.setTotalClasses(result.totalClasses());
        analysis.setTotalMethods(result.totalMethods());

        analysis.setAverageMethodComplexity(
                result.averageMethodComplexity()
        );

        analysis.setMaxMethodComplexity(
                result.maxMethodComplexity()
        );

        analysis.setComplexMethods(
                result.complexMethods()
        );

        analysis.setTotalClassMethods(
                result.totalClassMethods()
        );

        analysis.setTotalClassFields(
                result.totalClassFields()
        );

        analysis.setMaxClassLoc(
                result.maxClassLoc()
        );

        analysis.setTotalDependencies(
                result.totalDependencies()
        );

        analysis.setAverageClassDependencies(
                result.averageClassDependencies()
        );

        analysis.setMaxClassDependencies(
                result.maxClassDependencies()
        );

        analysis.setHighlyCoupledClasses(
                result.highlyCoupledClasses()
        );

        analysis.setTotalSharedFieldPairs(
                result.totalSharedFieldPairs()
        );

        analysis.setAverageClassCohesion(
                result.averageClassCohesion()
        );

        analysis.setLowCohesionClasses(
                result.lowCohesionClasses()
        );

        analysis.setAverageClassLoc(
                result.averageClassLoc()
        );

        analysis.setAverageMethodLoc(
                result.averageMethodLoc()
        );

        analysis.setComplexMethodPercentage(
                result.complexMethodPercentage()
        );

        analysis.setHighlyCoupledClassPercentage(
                result.highlyCoupledClassPercentage()
        );

        analysis.setLowCohesionClassPercentage(
                result.lowCohesionClassPercentage()
        );

        RiskScore riskScore = result.riskScore();

        if (riskScore != null) {

            analysis.setRiskScore(
                    BigDecimal.valueOf(riskScore.score())
            );

            analysis.setRiskLevel(
                    riskScore.level()
            );

            analysis.setRiskExplanation(
                    riskScore.explanation()
            );

            analysis.setComplexityRisk(
                    riskScore.complexityRisk()
            );

            analysis.setCouplingRisk(
                    riskScore.couplingRisk()
            );

            analysis.setCohesionRisk(
                    riskScore.cohesionRisk()
            );

            analysis.setSizeRisk(
                    riskScore.sizeRisk()
            );

            analysis.setCodeSmellRisk(
                    riskScore.codeSmellRisk()
            );

            analysis.setDependencyRisk(
                    riskScore.dependencyRisk()
            );

            analysis.setArchitectureRisk(
                    riskScore.architectureRisk()
            );

            analysis.setChurnRisk(
                    riskScore.churnRisk()
            );

            analysis.setHotspotRisk(
                    riskScore.hotspotRisk()
            );
        }

        try {
            analysis.setDetailsJson(
                    jsonMapper.writeValueAsString(AnalysisDetails.from(result))
            );
        } catch (Exception ex) {
            logger.warn("Failed to serialize detailed analysis breakdown for analysisId={}", analysis.getId(), ex);
        }
    }
}