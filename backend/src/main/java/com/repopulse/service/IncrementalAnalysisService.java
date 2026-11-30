package com.repopulse.service;

import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.PullRequestChangedFile;
import com.repopulse.dto.SmellThresholds;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Performs incremental static analysis restricted to Java and Python files modified in a Pull Request
 * while resolving class/module dependencies against the repository's full index.
 */
@Service
public class IncrementalAnalysisService {

    private final JavaAnalysisService javaAnalysisService;
    private final PythonAnalysisService pythonAnalysisService;
    private final CodeSmellService codeSmellService;

    public IncrementalAnalysisService(JavaAnalysisService javaAnalysisService) {
        this(javaAnalysisService, new PythonAnalysisService());
    }

    @Autowired
    public IncrementalAnalysisService(
            JavaAnalysisService javaAnalysisService,
            PythonAnalysisService pythonAnalysisService) {
        this.javaAnalysisService = javaAnalysisService;
        this.pythonAnalysisService = pythonAnalysisService;
        this.codeSmellService = javaAnalysisService != null && javaAnalysisService.getCodeSmellService() != null
                ? javaAnalysisService.getCodeSmellService()
                : new CodeSmellService();
    }

    public List<JavaFileAnalysis> analyzeChangedFiles(
            Path repositoryPath,
            List<PullRequestChangedFile> changedFiles) throws Exception {
        return analyzeChangedFiles(repositoryPath, changedFiles, null);
    }

    public List<JavaFileAnalysis> analyzeChangedFiles(
            Path repositoryPath,
            List<PullRequestChangedFile> changedFiles,
            SmellThresholds explicitThresholds) throws Exception {

        if (changedFiles == null || changedFiles.isEmpty()) {
            return List.of();
        }

        List<PullRequestChangedFile> targetJavaFiles = changedFiles.stream()
                .filter(file -> file.isJavaFile() && !file.isDeleted())
                .toList();

        List<PullRequestChangedFile> targetPythonFiles = changedFiles.stream()
                .filter(file -> file.isPythonFile() && !file.isDeleted())
                .toList();

        if (targetJavaFiles.isEmpty() && targetPythonFiles.isEmpty()) {
            return List.of();
        }

        Path normalizedRoot = repositoryPath.toAbsolutePath().normalize();
        SmellThresholds thresholds = explicitThresholds != null
                ? explicitThresholds
                : codeSmellService.estimateThresholdsByRepoSize(estimateRepositorySourceLoc(normalizedRoot));
        List<JavaFileAnalysis> analyses = new ArrayList<>();

        if (!targetJavaFiles.isEmpty()) {
            List<Path> allJavaFiles = javaAnalysisService.findJavaFiles(repositoryPath);
            Set<String> repositoryClasses = javaAnalysisService.findRepositoryClasses(allJavaFiles);

            for (PullRequestChangedFile changedFile : targetJavaFiles) {
                Path resolved = normalizedRoot.resolve(changedFile.filename()).normalize();
                if (!resolved.startsWith(normalizedRoot) || !Files.isRegularFile(resolved)) {
                    continue;
                }

                try {
                    JavaFileAnalysis fileAnalysis = javaAnalysisService.analyzeJavaFile(
                            resolved,
                            repositoryClasses,
                            thresholds
                    );
                    analyses.add(new JavaFileAnalysis(
                            changedFile.filename(),
                            fileAnalysis.loc(),
                            fileAnalysis.classes(),
                            fileAnalysis.methods(),
                            fileAnalysis.classMetrics(),
                            fileAnalysis.codeSmells(),
                            null
                    ));
                } catch (Exception ex) {
                    analyses.add(new JavaFileAnalysis(
                            changedFile.filename(),
                            0,
                            List.of(),
                            List.of(),
                            List.of(),
                            List.of(),
                            ex.getMessage()
                    ));
                }
            }
        }

        if (!targetPythonFiles.isEmpty()) {
            List<Path> pythonPaths = new ArrayList<>();
            Map<Path, String> pathToRelativeName = new HashMap<>();

            for (PullRequestChangedFile changedFile : targetPythonFiles) {
                Path resolved = normalizedRoot.resolve(changedFile.filename()).normalize();
                if (!resolved.startsWith(normalizedRoot) || !Files.isRegularFile(resolved)) {
                    continue;
                }
                pythonPaths.add(resolved);
                pathToRelativeName.put(resolved, changedFile.filename());
            }

            if (!pythonPaths.isEmpty()) {
                List<JavaFileAnalysis> pythonResults = pythonAnalysisService.analyzeFiles(
                        repositoryPath,
                        pythonPaths,
                        thresholds
                );
                for (JavaFileAnalysis pyResult : pythonResults) {
                    Path resultPath = Path.of(pyResult.file()).toAbsolutePath().normalize();
                    String relativeName = pathToRelativeName.getOrDefault(resultPath, pyResult.file());
                    analyses.add(new JavaFileAnalysis(
                            relativeName,
                            pyResult.loc(),
                            pyResult.classes(),
                            pyResult.methods(),
                            pyResult.classMetrics(),
                            pyResult.codeSmells(),
                            pyResult.error()
                    ));
                }
            }
        }

        return analyses;
    }

    private long estimateRepositorySourceLoc(Path repoRoot) {
        if (repoRoot == null || !Files.isDirectory(repoRoot)) {
            return 0L;
        }
        Set<String> ignoredDirs = Set.of(
                ".git", ".hg", ".svn", "target", "build", "dist", "node_modules",
                "__pycache__", ".venv", "venv", "env", ".env", ".tox", ".pytest_cache"
        );
        long totalLines = 0L;
        try (Stream<Path> walk = Files.walk(repoRoot)) {
            List<Path> sourceFiles = walk
                    .filter(Files::isRegularFile)
                    .filter(p -> {
                        String name = p.getFileName().toString();
                        return name.endsWith(".java") || name.endsWith(".py");
                    })
                    .filter(p -> {
                        Path rel = repoRoot.relativize(p);
                        for (int i = 0; i < rel.getNameCount() - 1; i++) {
                            String dir = rel.getName(i).toString();
                            if (ignoredDirs.contains(dir) || dir.startsWith(".")) {
                                return false;
                            }
                        }
                        return true;
                    })
                    .toList();
            for (Path file : sourceFiles) {
                try (Stream<String> lines = Files.lines(file)) {
                    totalLines += lines.count();
                } catch (IOException ignored) {
                    // Skip unreadable files during quick size estimation.
                }
            }
        } catch (IOException ignored) {
            return 0L;
        }
        return totalLines;
    }
}
