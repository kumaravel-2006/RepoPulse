package com.repopulse.service;

import com.repopulse.client.GitHubApiClient;
import com.repopulse.dto.ClaimedPullRequestAnalysis;
import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.PullRequestAnalysisJob;
import com.repopulse.dto.PullRequestChangedFile;
import com.repopulse.dto.PullRequestRiskReport;
import com.repopulse.entity.RiskLevel;
import com.repopulse.exception.NonRetryableAnalysisException;
import com.repopulse.exception.TransientAnalysisException;
import org.eclipse.jgit.api.errors.InvalidRemoteException;
import org.eclipse.jgit.api.errors.TransportException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PullRequestWorkerServiceTest {

    @Mock
    private PullRequestPersistenceService persistenceService;

    @Mock
    private GitHubApiClient gitHubApiClient;

    @Mock
    private GitService gitService;

    @Mock
    private IncrementalAnalysisService incrementalAnalysisService;

    @Mock
    private PullRequestRiskService pullRequestRiskService;

    @TempDir
    Path tempWorkspaceRoot;

    private PullRequestWorkerService workerService;

    @BeforeEach
    void setUp() {
        workerService = new PullRequestWorkerService(
                persistenceService,
                gitHubApiClient,
                gitService,
                incrementalAnalysisService,
                pullRequestRiskService,
                new PullRequestCommentFormatter(),
                tempWorkspaceRoot.toString(),
                ""
        );
    }

    @Test
    void processShouldAnalyzeChangedFilesPostCommentAndCleanWorkspace() throws Exception {
        ClaimedPullRequestAnalysis claimed = new ClaimedPullRequestAnalysis(
                88L,
                5L,
                "owner/repopulse",
                "https://github.com/owner/repopulse.git",
                "gho_token123",
                17,
                "Add PR intel",
                "abc1234",
                "0001112"
        );

        List<PullRequestChangedFile> changedFiles = List.of(
                new PullRequestChangedFile("src/App.java", "modified", 10, 2)
        );
        List<JavaFileAnalysis> fileAnalyses = List.of(
                new JavaFileAnalysis("src/App.java", 30, List.of("App"), List.of(), List.of(), List.of(), null)
        );
        PullRequestRiskReport report = new PullRequestRiskReport(
                1, 1, 10, 2, 0, 0, 2, 2.0, 0, 0,
                5.0, 0.0, 0.0, 4.0, 2.35, RiskLevel.LOW,
                "Low risk PR", fileAnalyses, List.of()
        );

        when(persistenceService.tryClaimForExecution(88L, 5L)).thenReturn(Optional.of(claimed));

        AtomicReference<Path> capturedDir = new AtomicReference<>();
        doAnswer(inv -> {
            Path dir = Path.of((String) inv.getArgument(1));
            capturedDir.set(dir);
            return dir.toString();
        }).when(gitService).clonePullRequestHead(
                eq("https://github.com/owner/repopulse.git"),
                anyString(),
                eq(17),
                eq("abc1234"),
                eq("gho_token123")
        );

        when(gitHubApiClient.getPullRequestFiles("gho_token123", "owner", "repopulse", 17))
                .thenReturn(changedFiles);
        when(incrementalAnalysisService.analyzeChangedFiles(any(Path.class), eq(changedFiles)))
                .thenReturn(fileAnalyses);
        when(pullRequestRiskService.calculateRisk(changedFiles, fileAnalyses))
                .thenReturn(report);
        when(gitHubApiClient.upsertPullRequestComment(
                eq("gho_token123"),
                eq("owner"),
                eq("repopulse"),
                eq(17),
                anyString(),
                eq(PullRequestCommentFormatter.COMMENT_MARKER)))
                .thenReturn("https://github.com/owner/repopulse/pull/17#issuecomment-1");

        workerService.process(new PullRequestAnalysisJob(88L, 5L, 17, "abc1234"));

        verify(persistenceService).completeAnalysis(
                88L,
                report,
                "https://github.com/owner/repopulse/pull/17#issuecomment-1"
        );
        assertThat(capturedDir.get()).isNotNull();
        assertThat(Files.exists(capturedDir.get())).isFalse();
    }

    @Test
    void processShouldSkipDuplicateJob() throws Exception {
        when(persistenceService.tryClaimForExecution(88L, 5L)).thenReturn(Optional.empty());

        workerService.process(new PullRequestAnalysisJob(88L, 5L, 17, "abc1234"));

        verify(gitService, never()).clonePullRequestHead(anyString(), anyString(), anyInt(), anyString(), any());
        verify(persistenceService, never()).completeAnalysis(any(), any(), any());
    }

    @Test
    void processShouldReleaseForRetryOnTransientFailureAndMarkFailedOnPermanentFailure() throws Exception {
        ClaimedPullRequestAnalysis claimed = new ClaimedPullRequestAnalysis(
                88L, 5L, "owner/repopulse", "https://github.com/owner/repopulse.git",
                "gho_token123", 17, "Add PR intel", "abc1234", "0001112"
        );
        when(persistenceService.tryClaimForExecution(88L, 5L)).thenReturn(Optional.of(claimed));
        when(gitService.clonePullRequestHead(anyString(), anyString(), anyInt(), anyString(), any()))
                .thenThrow(new TransportException("Temporary network error"));

        assertThatThrownBy(() -> workerService.process(new PullRequestAnalysisJob(88L, 5L, 17, "abc1234")))
                .isInstanceOf(TransientAnalysisException.class);
        verify(persistenceService).releaseForRetry(eq(88L), anyString());

        doThrow(new InvalidRemoteException("Invalid remote"))
                .when(gitService)
                .clonePullRequestHead(anyString(), anyString(), anyInt(), anyString(), any());

        assertThatThrownBy(() -> workerService.process(new PullRequestAnalysisJob(88L, 5L, 17, "abc1234")))
                .isInstanceOf(NonRetryableAnalysisException.class);
        verify(persistenceService).markFailedIfNotTerminal(eq(88L), anyString());
    }
}
