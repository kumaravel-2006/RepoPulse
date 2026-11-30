package com.repopulse.service;

import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.JavaRepositoryAnalysis;
import com.repopulse.dto.PullRequestChangedFile;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PythonAnalysisServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void analyzesPythonRepositoryAndComputesMetricsAndSmells() throws Exception {
        Path pkgDir = tempDir.resolve("app");
        Files.createDirectories(pkgDir);

        Files.writeString(pkgDir.resolve("helper.py"), """
                class Helper:
                    def ping(self):
                        return "pong"
                """);

        Files.writeString(pkgDir.resolve("service.py"), """
                from app.helper import Helper

                class OrderService:
                    def __init__(self):
                        self.repo = Helper()

                    def process(self, a, b, c, d, e):
                        if a:
                            if b:
                                if c:
                                    if d:
                                        if e:
                                            return self.repo.ping()
                        try:
                            return "ok"
                        except Exception:
                            pass
                """);

        Files.writeString(tempDir.resolve("broken.py"), "def broken(:\n");

        try (Git git = Git.init().setDirectory(tempDir.toFile()).call()) {
            git.add().addFilepattern(".").call();
            git.commit()
                    .setMessage("initial commit")
                    .setAuthor("Test User", "test@example.com")
                    .call();
        }

        PythonAnalysisService pythonService = new PythonAnalysisService();
        assertTrue(pythonService.hasPythonFiles(tempDir));

        JavaRepositoryAnalysisService repoService = new JavaRepositoryAnalysisService(
                new JavaAnalysisService(new ComplexityMetricService(), new CodeSmellService()),
                pythonService,
                new RiskScoreService(),
                new DependencyGraphService(),
                new PackageDependencyGraphService(),
                new CircularDependencyService(),
                new ArchitectureViolationService(),
                new GitHistoryService()
        );

        JavaRepositoryAnalysis result = repoService.analyzeRepository(tempDir, "demo/py-repo");

        assertEquals(3, result.totalFiles());
        assertEquals(2, result.analyzedFiles());
        assertEquals(1, result.failedFiles());
        assertEquals(2, result.totalClasses());
        assertTrue(result.totalMethods() >= 3);
        assertNotNull(result.riskScore());
        assertTrue(result.codeSmells().stream().anyMatch(s -> "DEEP_NESTING".equals(s.smellType())));
        assertTrue(result.codeSmells().stream().anyMatch(s -> "TOO_MANY_PARAMETERS".equals(s.smellType())));
        assertTrue(result.codeSmells().stream().anyMatch(s -> "EMPTY_CATCH".equals(s.smellType())));
    }

    @Test
    void incrementalAnalysisSupportsChangedPythonFiles() throws Exception {
        Path pkgDir = tempDir.resolve("core");
        Files.createDirectories(pkgDir);
        Files.writeString(pkgDir.resolve("utils.py"), "def greet(name):\n    return f'hi {name}'\n");

        IncrementalAnalysisService incrementalService = new IncrementalAnalysisService(
                new JavaAnalysisService(new ComplexityMetricService(), new CodeSmellService()),
                new PythonAnalysisService()
        );

        List<JavaFileAnalysis> results = incrementalService.analyzeChangedFiles(
                tempDir,
                List.of(new PullRequestChangedFile("core/utils.py", "modified", 2, 0))
        );

        assertEquals(1, results.size());
        assertEquals("core/utils.py", results.get(0).file());
        assertNull(results.get(0).error());
        assertEquals(1, results.get(0).methods().size());
        assertEquals("greet", results.get(0).methods().get(0).name());
    }

    @Test
    void pythonRepositoryUsesAdaptiveThresholdsForSmallRepo() throws Exception {
        Path pkgDir = tempDir.resolve("smallpy");
        Files.createDirectories(pkgDir);

        StringBuilder sb = new StringBuilder("class CompactProcessor:\n");
        sb.append("    def long_helper(self):\n");
        for (int i = 0; i < 34; i++) {
            sb.append("        x_").append(i).append(" = ").append(i).append("\n");
        }
        sb.append("        return x_0\n");
        Files.writeString(pkgDir.resolve("processor.py"), sb.toString());

        PythonAnalysisService pythonService = new PythonAnalysisService();
        List<JavaFileAnalysis> analyses = pythonService.analyzeRepository(tempDir);

        assertEquals(1, analyses.size());
        assertTrue(analyses.get(0).codeSmells().stream().anyMatch(s ->
                "LONG_METHOD".equals(s.smellType())
                        && "long_helper".equals(s.methodName())
                        && s.threshold() == 30));
    }
}
