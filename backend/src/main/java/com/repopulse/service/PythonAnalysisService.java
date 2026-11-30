package com.repopulse.service;

import com.repopulse.dto.JavaFileAnalysis;
import com.repopulse.dto.SmellThresholds;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Thin subprocess bridge that executes the bundled Python AST/Radon analyzer script
 * and deserializes its JSON output into {@link JavaFileAnalysis} records.
 */
@Service
public class PythonAnalysisService {

    private static final Logger logger = LoggerFactory.getLogger(PythonAnalysisService.class);
    private static final String SCRIPT_RESOURCE_PATH = "scripts/python_analyzer.py";
    private static final Set<String> IGNORED_DIRS = Set.of(
            ".git", ".hg", ".svn", "__pycache__", ".venv", "venv",
            "env", ".env", "node_modules", ".tox", ".pytest_cache",
            ".mypy_cache", "dist", "build", "site-packages"
    );

    private final String pythonExecutable;
    private final long timeoutSeconds;
    private final JsonMapper jsonMapper;

    public PythonAnalysisService() {
        this("python", 120);
    }

    @Autowired
    public PythonAnalysisService(
            @Value("${repopulse.python.executable:python}") String pythonExecutable,
            @Value("${repopulse.python.timeout-seconds:120}") long timeoutSeconds) {
        this.pythonExecutable = pythonExecutable;
        this.timeoutSeconds = timeoutSeconds;
        this.jsonMapper = JsonMapper.builder().build();
    }

    /**
     * Checks whether the repository contains at least one analyzable Python file.
     */
    public boolean hasPythonFiles(Path repositoryPath) throws IOException {
        if (repositoryPath == null || !Files.isDirectory(repositoryPath)) {
            return false;
        }
        try (Stream<Path> walk = Files.walk(repositoryPath)) {
            return walk.filter(Files::isRegularFile)
                    .filter(path -> path.toString().endsWith(".py"))
                    .anyMatch(path -> !isInIgnoredDir(repositoryPath, path));
        }
    }

    /**
     * Analyzes all Python files under the given repository root.
     */
    public List<JavaFileAnalysis> analyzeRepository(Path repositoryPath) throws Exception {
        return analyzeFiles(repositoryPath, List.of());
    }

    /**
     * Analyzes either all Python files (when {@code targetFiles} is empty) or only the
     * specified subset of Python files while resolving imports against the full repository.
     */
    public List<JavaFileAnalysis> analyzeFiles(
            Path repositoryPath,
            List<Path> targetFiles) throws Exception {
        return analyzeFiles(repositoryPath, targetFiles, null);
    }

    /**
     * Analyzes either all Python files (when {@code targetFiles} is empty) or only the
     * specified subset of Python files while resolving imports against the full repository,
     * optionally overriding size/structural smell thresholds.
     */
    public List<JavaFileAnalysis> analyzeFiles(
            Path repositoryPath,
            List<Path> targetFiles,
            SmellThresholds thresholds) throws Exception {

        if (repositoryPath == null || !Files.isDirectory(repositoryPath)) {
            throw new IllegalArgumentException("Repository path does not exist: " + repositoryPath);
        }

        Path tempScript = Files.createTempFile("repopulse-python-analyzer-", ".py");
        try {
            ClassPathResource resource = new ClassPathResource(SCRIPT_RESOURCE_PATH);
            try (InputStream in = resource.getInputStream()) {
                Files.copy(in, tempScript, StandardCopyOption.REPLACE_EXISTING);
            }

            List<String> command = new ArrayList<>();
            command.add(pythonExecutable);
            command.add(tempScript.toAbsolutePath().toString());
            command.add(repositoryPath.toAbsolutePath().normalize().toString());

            if (thresholds != null) {
                command.add("--long-method-threshold");
                command.add(String.valueOf(thresholds.longMethodThreshold()));
                command.add("--large-class-threshold");
                command.add(String.valueOf(thresholds.largeClassThreshold()));
                command.add("--deep-nesting-threshold");
                command.add(String.valueOf(thresholds.deepNestingThreshold()));
                command.add("--too-many-parameters-threshold");
                command.add(String.valueOf(thresholds.tooManyParametersThreshold()));
            }

            if (targetFiles != null && !targetFiles.isEmpty()) {
                command.add("--files");
                for (Path target : targetFiles) {
                    command.add(target.toAbsolutePath().normalize().toString());
                }
            }

            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(false);
            Process process = pb.start();

            CompletableFuture<String> stdoutFuture = CompletableFuture.supplyAsync(() -> readStream(process.getInputStream()));
            CompletableFuture<String> stderrFuture = CompletableFuture.supplyAsync(() -> readStream(process.getErrorStream()));

            boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                throw new IllegalStateException(
                        "Python analyzer timed out after " + timeoutSeconds + " seconds"
                );
            }

            String stdout = stdoutFuture.get(5, TimeUnit.SECONDS);
            String stderr = stderrFuture.get(5, TimeUnit.SECONDS);
            int exitCode = process.exitValue();

            if (exitCode != 0) {
                logger.error("Python analyzer failed (exitCode={}): {}", exitCode, stderr);
                throw new IllegalStateException(
                        "Python analyzer failed with exit code " + exitCode + ": " + stderr
                );
            }

            if (stdout == null || stdout.isBlank()) {
                return List.of();
            }

            return jsonMapper.readValue(stdout, new TypeReference<List<JavaFileAnalysis>>() {});
        } finally {
            Files.deleteIfExists(tempScript);
        }
    }

    private String readStream(InputStream stream) {
        try (stream) {
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private boolean isInIgnoredDir(Path root, Path file) {
        Path relative = root.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize());
        for (int i = 0; i < relative.getNameCount() - 1; i++) {
            String dirName = relative.getName(i).toString();
            if (IGNORED_DIRS.contains(dirName) || dirName.startsWith(".")) {
                return true;
            }
        }
        return false;
    }
}
