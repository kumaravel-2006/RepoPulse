package com.repopulse.service;

import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.PullRequestChangedFile;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Performs incremental static analysis restricted to Java files modified in a Pull Request
 * while resolving class dependencies against the repository's full class index.
 */
@Service
public class IncrementalAnalysisService {

    private final JavaAnalysisService javaAnalysisService;

    public IncrementalAnalysisService(JavaAnalysisService javaAnalysisService) {
        this.javaAnalysisService = javaAnalysisService;
    }

    public List<JavaFileAnalysis> analyzeChangedFiles(
            Path repositoryPath,
            List<PullRequestChangedFile> changedFiles) throws Exception {

        if (changedFiles == null || changedFiles.isEmpty()) {
            return List.of();
        }

        List<PullRequestChangedFile> targetJavaFiles = changedFiles.stream()
                .filter(file -> file.isJavaFile() && !file.isDeleted())
                .toList();

        if (targetJavaFiles.isEmpty()) {
            return List.of();
        }

        List<Path> allJavaFiles = javaAnalysisService.findJavaFiles(repositoryPath);
        Set<String> repositoryClasses = javaAnalysisService.findRepositoryClasses(allJavaFiles);

        Path normalizedRoot = repositoryPath.toAbsolutePath().normalize();
        List<JavaFileAnalysis> analyses = new ArrayList<>();

        for (PullRequestChangedFile changedFile : targetJavaFiles) {
            Path resolved = normalizedRoot.resolve(changedFile.filename()).normalize();
            if (!resolved.startsWith(normalizedRoot) || !Files.isRegularFile(resolved)) {
                continue;
            }

            try {
                JavaFileAnalysis fileAnalysis = javaAnalysisService.analyzeJavaFile(
                        resolved,
                        repositoryClasses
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

        return analyses;
    }
}
