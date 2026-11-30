package com.repopulse.service;

import com.repopulse.dto.AnalysisJob;
import com.repopulse.dto.ClaimedAnalysis;
import com.repopulse.dto.GitCommitAnalysis;
import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.JavaRepositoryAnalysis;
import com.repopulse.dto.RiskScore;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalysisWorkerServiceTest {

    @Mock
    private AnalysisPersistenceService persistenceService;

    @Mock
    private GitService gitService;

    @Mock
    private JavaRepositoryAnalysisService repositoryAnalysisService;

    @TempDir
    Path tempWorkspaceRoot;

    private AnalysisWorkerService workerService;

    @BeforeEach
    void setUp() {
        workerService = new AnalysisWorkerService(
                persistenceService,
                gitService,
                repositoryAnalysisService,
                tempWorkspaceRoot.toString()
        );
    }

    @Test
    void processShouldClaimCloneAnalyzePersistAndCleanWorkspace() throws Exception {
        AnalysisJob job = new AnalysisJob(42L, 5L);
        ClaimedAnalysis claimed = new ClaimedAnalysis(
                42L,
                5L,
                "owner/repopulse",
                "https://github.com/owner/repopulse.git",
                "user-oauth-token"
        );
        JavaRepositoryAnalysis result = sampleResult("owner/repopulse");

        when(persistenceService.tryClaimForExecution(42L, 5L))
                .thenReturn(Optional.of(claimed));

        AtomicReference<Path> capturedClonePath = new AtomicReference<>();
        doAnswer(invocation -> {
            String localPath = invocation.getArgument(1);
            Path path = Path.of(localPath);
            capturedClonePath.set(path);
            Files.writeString(path.resolve("Sample.java"), "class Sample {}");
            return localPath;
        }).when(gitService).cloneRepository(
                eq("https://github.com/owner/repopulse.git"),
                anyString(),
                eq("user-oauth-token")
        );

        when(repositoryAnalysisService.analyzeRepository(any(Path.class), eq("owner/repopulse")))
                .thenReturn(result);

        workerService.process(job);

        verify(persistenceService).completeAnalysis(42L, result);
        assertThat(capturedClonePath.get()).isNotNull();
        assertThat(Files.exists(capturedClonePath.get())).isFalse();
    }

    @Test
    void processShouldUseFallbackTokenWhenUserTokenIsBlank() throws Exception {
        AnalysisWorkerService workerWithFallback = new AnalysisWorkerService(
                persistenceService,
                gitService,
                repositoryAnalysisService,
                tempWorkspaceRoot.toString(),
                "fallback-token"
        );
        ClaimedAnalysis claimed = new ClaimedAnalysis(
                42L,
                5L,
                "owner/repopulse",
                "https://github.com/owner/repopulse.git",
                "  "
        );
        JavaRepositoryAnalysis result = sampleResult("owner/repopulse");
        when(persistenceService.tryClaimForExecution(42L, 5L)).thenReturn(Optional.of(claimed));
        when(gitService.cloneRepository(eq("https://github.com/owner/repopulse.git"), anyString(), eq("fallback-token")))
                .thenAnswer(inv -> inv.getArgument(1));
        when(repositoryAnalysisService.analyzeRepository(any(Path.class), eq("owner/repopulse")))
                .thenReturn(result);

        workerWithFallback.process(new AnalysisJob(42L, 5L));

        verify(gitService).cloneRepository(eq("https://github.com/owner/repopulse.git"), anyString(), eq("fallback-token"));
        verify(persistenceService).completeAnalysis(42L, result);
    }

    @Test
    void processShouldSkipDuplicateMessageWhenClaimReturnsEmpty() throws Exception {
        when(persistenceService.tryClaimForExecution(42L, 5L)).thenReturn(Optional.empty());

        workerService.process(new AnalysisJob(42L, 5L));

        verify(gitService, never()).cloneRepository(anyString(), anyString(), any());
        verify(repositoryAnalysisService, never()).analyzeRepository(any(), anyString());
        verify(persistenceService, never()).completeAnalysis(any(), any());
    }

    @Test
    void processShouldReleaseForRetryOnTransientFailureAndCleanWorkspace() throws Exception {
        ClaimedAnalysis claimed = new ClaimedAnalysis(
                42L,
                5L,
                "owner/repopulse",
                "https://github.com/owner/repopulse.git"
        );
        when(persistenceService.tryClaimForExecution(42L, 5L)).thenReturn(Optional.of(claimed));
        when(gitService.cloneRepository(anyString(), anyString(), isNull()))
                .thenThrow(new TransportException("Temporary GitHub timeout"));

        assertThatThrownBy(() -> workerService.process(new AnalysisJob(42L, 5L)))
                .isInstanceOf(TransientAnalysisException.class);

        verify(persistenceService).releaseForRetry(eq(42L), anyString());
        verify(persistenceService, never()).markFailedIfNotTerminal(any(), anyString());
        try (var entries = Files.list(tempWorkspaceRoot)) {
            assertThat(entries.toList()).isEmpty();
        }
    }

    @Test
    void processShouldMarkFailedImmediatelyOnPermanentFailure() throws Exception {
        ClaimedAnalysis claimed = new ClaimedAnalysis(
                42L,
                5L,
                "owner/repopulse",
                "invalid://remote"
        );
        when(persistenceService.tryClaimForExecution(42L, 5L)).thenReturn(Optional.of(claimed));
        when(gitService.cloneRepository(anyString(), anyString(), isNull()))
                .thenThrow(new InvalidRemoteException("Invalid remote URL"));

        assertThatThrownBy(() -> workerService.process(new AnalysisJob(42L, 5L)))
                .isInstanceOf(NonRetryableAnalysisException.class);

        verify(persistenceService).markFailedIfNotTerminal(eq(42L), anyString());
        verify(persistenceService, never()).releaseForRetry(any(), anyString());
    }

    @Test
    void javaAnalysisServiceShouldSafelyParseConcurrentlyAcrossThreads(@TempDir Path javaDir) throws Exception {
        Path javaFile = javaDir.resolve("ConcurrentSample.java");
        Files.writeString(javaFile, """
                package com.example;

                public class ConcurrentSample {
                    private int value;

                    public int compute(int input) {
                        if (input > 0 && value >= 0) {
                            return input + value;
                        }
                        return 0;
                    }
                }
                """);

        JavaAnalysisService javaAnalysisService = new JavaAnalysisService(
                new ComplexityMetricService(),
                new CodeSmellService()
        );

        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            List<Callable<JavaFileAnalysis>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> javaAnalysisService.analyzeJavaFile(javaFile, Set.of("ConcurrentSample")));
            }
            List<Future<JavaFileAnalysis>> futures = executor.invokeAll(tasks);
            for (Future<JavaFileAnalysis> future : futures) {
                JavaFileAnalysis analysis = future.get();
                assertThat(analysis.error()).isNull();
                assertThat(analysis.classes()).containsExactly("ConcurrentSample");
                assertThat(analysis.methods()).hasSize(1);
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private JavaRepositoryAnalysis sampleResult(String repoName) {
        return new JavaRepositoryAnalysis(
                repoName,
                1, 1, 0, 10,
                1, 1,
                1.0, 1, 0,
                1, 0, 10,
                0, 0.0, 0, 0,
                0, 1.0, 0,
                10.0, 10.0, 0.0, 0.0, 0.0,
                List.of(),
                List.of(),
                List.of(),
                new GitCommitAnalysis(1),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                new RiskScore(10.0, RiskLevel.LOW, 0, 0, 0, 0, 0, 0, 0, 0, 0, "Clean")
        );
    }
}
