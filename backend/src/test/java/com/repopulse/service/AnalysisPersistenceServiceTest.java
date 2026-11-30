package com.repopulse.service;

import com.repopulse.dto.ClaimedAnalysis;
import com.repopulse.dto.GitCommitAnalysis;
import com.repopulse.dto.JavaRepositoryAnalysis;
import com.repopulse.dto.RiskScore;
import com.repopulse.entity.Analysis;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.RiskLevel;
import com.repopulse.entity.User;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.repository.AnalysisRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalysisPersistenceServiceTest {

    @Mock
    private AnalysisRepository analysisRepository;

    private AnalysisPersistenceService persistenceService;

    private GitHubRepository repository;

    @BeforeEach
    void setUp() {
        persistenceService = new AnalysisPersistenceService(analysisRepository);
        User user = new User();
        user.setGithubAccessToken("gho_test_token");
        repository = new GitHubRepository();
        ReflectionTestUtils.setField(repository, "id", 5L);
        repository.setUser(user);
        repository.setFullName("owner/repopulse");
        repository.setCloneUrl("https://github.com/owner/repopulse.git");
    }

    @Test
    void createPendingAnalysisShouldInitializePendingState() {
        when(analysisRepository.save(any(Analysis.class))).thenAnswer(inv -> inv.getArgument(0));

        Analysis saved = persistenceService.createPendingAnalysis(repository);

        assertThat(saved.getRepository()).isSameAs(repository);
        assertThat(saved.getStatus()).isEqualTo(AnalysisStatus.PENDING);
        assertThat(saved.getStartedAt()).isNull();
        assertThat(saved.getCompletedAt()).isNull();
        assertThat(saved.getErrorMessage()).isNull();
    }

    @Test
    void tryClaimForExecutionShouldClaimPendingAnalysisAtomically() {
        Analysis claimedEntity = new Analysis();
        ReflectionTestUtils.setField(claimedEntity, "id", 42L);
        claimedEntity.setRepository(repository);
        claimedEntity.setStatus(AnalysisStatus.RUNNING);

        when(analysisRepository.claimPendingAnalysis(eq(42L), any(Instant.class))).thenReturn(1);
        when(analysisRepository.findWithRepositoryById(42L)).thenReturn(Optional.of(claimedEntity));

        Optional<ClaimedAnalysis> result = persistenceService.tryClaimForExecution(42L, 5L);

        assertThat(result).isPresent();
        assertThat(result.get().analysisId()).isEqualTo(42L);
        assertThat(result.get().repositoryId()).isEqualTo(5L);
        assertThat(result.get().repositoryFullName()).isEqualTo("owner/repopulse");
        assertThat(result.get().cloneUrl()).isEqualTo("https://github.com/owner/repopulse.git");
        assertThat(result.get().githubAccessToken()).isEqualTo("gho_test_token");
    }

    @Test
    void tryClaimForExecutionShouldSkipDuplicateWhenAlreadyCompletedOrRunning() {
        Analysis completed = new Analysis();
        ReflectionTestUtils.setField(completed, "id", 42L);
        completed.setStatus(AnalysisStatus.COMPLETED);

        when(analysisRepository.claimPendingAnalysis(eq(42L), any(Instant.class))).thenReturn(0);
        when(analysisRepository.findById(42L)).thenReturn(Optional.of(completed));

        Optional<ClaimedAnalysis> result = persistenceService.tryClaimForExecution(42L, 5L);

        assertThat(result).isEmpty();
    }

    @Test
    void tryClaimForExecutionShouldThrowNonRetryableWhenMissingOrRepositoryMismatched() {
        when(analysisRepository.claimPendingAnalysis(eq(99L), any(Instant.class))).thenReturn(0);
        when(analysisRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> persistenceService.tryClaimForExecution(99L, 5L))
                .isInstanceOf(NonRetryableAnalysisException.class);

        Analysis mismatched = new Analysis();
        ReflectionTestUtils.setField(mismatched, "id", 42L);
        mismatched.setRepository(repository);
        mismatched.setStatus(AnalysisStatus.RUNNING);

        when(analysisRepository.claimPendingAnalysis(eq(42L), any(Instant.class))).thenReturn(1);
        when(analysisRepository.findWithRepositoryById(42L)).thenReturn(Optional.of(mismatched));

        assertThatThrownBy(() -> persistenceService.tryClaimForExecution(42L, 777L))
                .isInstanceOf(NonRetryableAnalysisException.class);

        verify(analysisRepository).markFailedIfNotTerminal(
                eq(42L),
                any(Instant.class),
                eq("Repository mismatch for analysisId=42: expected=777, actual=5")
        );
    }

    @Test
    void lifecycleTransitionsShouldValidateStateAndPersistMetrics() {
        Analysis analysis = new Analysis();
        ReflectionTestUtils.setField(analysis, "id", 42L);
        analysis.setRepository(repository);
        analysis.setStatus(AnalysisStatus.PENDING);

        when(analysisRepository.save(any(Analysis.class))).thenAnswer(inv -> inv.getArgument(0));

        persistenceService.markRunning(analysis);
        assertThat(analysis.getStatus()).isEqualTo(AnalysisStatus.RUNNING);
        assertThat(analysis.getStartedAt()).isNotNull();

        JavaRepositoryAnalysis result = sampleAnalysisResult();
        persistenceService.markCompleted(analysis, result);

        assertThat(analysis.getStatus()).isEqualTo(AnalysisStatus.COMPLETED);
        assertThat(analysis.getCompletedAt()).isNotNull();
        assertThat(analysis.getTotalFiles()).isEqualTo(10);
        assertThat(analysis.getRiskScore()).isEqualByComparingTo(BigDecimal.valueOf(24.5));
        assertThat(analysis.getRiskLevel()).isEqualTo(RiskLevel.LOW);

        assertThatThrownBy(() -> persistenceService.markRunning(analysis))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> persistenceService.markFailed(analysis, "late failure"))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void releaseForRetryAndMarkFailedIfNotTerminalShouldDelegateWithNormalizedMessage() {
        persistenceService.releaseForRetry(42L, "  ");
        verify(analysisRepository).releaseRunningToPending(42L, "Analysis failed with an unknown error");

        persistenceService.markFailedIfNotTerminal(42L, "Network timeout");
        verify(analysisRepository).markFailedIfNotTerminal(eq(42L), any(Instant.class), eq("Network timeout"));
    }

    private JavaRepositoryAnalysis sampleAnalysisResult() {
        return new JavaRepositoryAnalysis(
                "owner/repopulse",
                10,
                10,
                0,
                500,
                5,
                20,
                2.5,
                6,
                1,
                20,
                12,
                100,
                4,
                0.8,
                2,
                0,
                3,
                0.9,
                0,
                50.0,
                15.0,
                5.0,
                0.0,
                0.0,
                List.of(),
                List.of(),
                List.of(),
                new GitCommitAnalysis(12),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                new RiskScore(
                        24.5,
                        RiskLevel.LOW,
                        10.0,
                        5.0,
                        5.0,
                        10.0,
                        0.0,
                        5.0,
                        0.0,
                        10.0,
                        5.0,
                        "Low risk"
                )
        );
    }
}
