package com.repopulse.understanding.job;

import com.github.javaparser.JavaParser;
import com.repopulse.entity.Analysis;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.User;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.AnalysisRepository;
import com.repopulse.service.GitService;
import com.repopulse.understanding.extract.*;
import com.repopulse.understanding.graph.GraphBuilder;
import com.repopulse.understanding.parse.ClassIndex;
import com.repopulse.understanding.parse.ParserFactory;
import com.repopulse.understanding.parse.SourceRootDiscovery;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Stream;

@Service
public class UnderstandingJobService {

    private static final Logger logger = LoggerFactory.getLogger(UnderstandingJobService.class);
    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    public record JobTriggerResult(UnderstandingJobEntity job, boolean alreadyCompleted) {}

    public record JobStats(
            int filesParsed,
            int filesSkipped,
            int classes,
            int endpoints,
            int edges,
            int unresolvedCalls,
            int parseErrors
    ) {}

    private final AnalysisRepository analysisRepository;
    private final UnderstandingJobRepository jobRepository;
    private final UnderstandingKafkaProducer kafkaProducer;
    private final GitService gitService;
    private final GraphBuilder graphBuilder;
    private final UnderstandingProperties properties;
    private final Path workspaceBaseDir;
    private final String fallbackToken;

    private final SourceRootDiscovery sourceRootDiscovery = new SourceRootDiscovery();
    private final ParserFactory parserFactory = new ParserFactory();
    private final LayerClassifier layerClassifier = new LayerClassifier();
    private final ModuleResolver moduleResolver = new ModuleResolver();
    private final InterfaceCollapser interfaceCollapser = new InterfaceCollapser();
    private final InjectionExtractor injectionExtractor = new InjectionExtractor();
    private final EndpointExtractor endpointExtractor = new EndpointExtractor();
    private final CallExtractor callExtractor = new CallExtractor();
    private final KafkaExtractor kafkaExtractor = new KafkaExtractor();
    private final TableResolver tableResolver = new TableResolver();

    public UnderstandingJobService(
            AnalysisRepository analysisRepository,
            UnderstandingJobRepository jobRepository,
            UnderstandingKafkaProducer kafkaProducer,
            GitService gitService,
            GraphBuilder graphBuilder,
            UnderstandingProperties properties,
            @Value("${repopulse.worker.workspace-dir:${java.io.tmpdir}/repopulse-workspaces}") String workspaceDir,
            @Value("${github.webhook.token:}") String fallbackToken) {
        this.analysisRepository = analysisRepository;
        this.jobRepository = jobRepository;
        this.kafkaProducer = kafkaProducer;
        this.gitService = gitService;
        this.graphBuilder = graphBuilder;
        this.properties = properties;
        this.workspaceBaseDir = Path.of(workspaceDir);
        this.fallbackToken = fallbackToken;
    }

    @Transactional
    public JobTriggerResult triggerUnderstanding(Long analysisId, boolean force) {
        Analysis analysis = analysisRepository.findWithRepositoryById(analysisId)
                .orElseThrow(() -> new ResourceNotFoundException("Analysis not found: " + analysisId));

        Optional<UnderstandingJobEntity> existingOpt =
                jobRepository.findTopByAnalysisIdOrderByCreatedAtDescIdDesc(analysisId);

        if (existingOpt.isPresent()) {
            UnderstandingJobEntity existing = existingOpt.get();
            if (existing.getStatus() == UnderstandingJobStatus.PENDING
                    || existing.getStatus() == UnderstandingJobStatus.RUNNING) {
                return new JobTriggerResult(existing, false);
            }
            if (existing.getStatus() == UnderstandingJobStatus.COMPLETED && !force) {
                return new JobTriggerResult(existing, true);
            }
        }

        UnderstandingJobEntity job = new UnderstandingJobEntity();
        job.setAnalysisId(analysis.getId());
        job.setStatus(UnderstandingJobStatus.PENDING);
        job.setCreatedAt(Instant.now());
        UnderstandingJobEntity saved = jobRepository.save(job);

        try {
            kafkaProducer.sendUnderstandingJob(new UnderstandingJobMessage(analysis.getId(), saved.getId()));
        } catch (RuntimeException ex) {
            markFailed(saved.getId(), "KAFKA_ENQUEUE_FAILED", ex.getMessage());
            throw ex;
        }

        return new JobTriggerResult(saved, false);
    }

    public UnderstandingJobEntity getLatestStatus(Long analysisId) {
        if (!analysisRepository.existsById(analysisId)) {
            throw new ResourceNotFoundException("Analysis not found: " + analysisId);
        }
        return jobRepository.findTopByAnalysisIdOrderByCreatedAtDescIdDesc(analysisId)
                .orElse(null);
    }

    public void processJob(UnderstandingJobMessage message) {
        if (message == null || message.analysisId() == null || message.jobId() == null) {
            return;
        }
        UnderstandingJobEntity job = jobRepository.findById(message.jobId()).orElse(null);
        if (job == null) {
            return;
        }
        if (job.getStatus() == UnderstandingJobStatus.COMPLETED
                || job.getStatus() == UnderstandingJobStatus.FAILED) {
            return;
        }

        job.setStatus(UnderstandingJobStatus.RUNNING);
        jobRepository.save(job);

        ExecutorService executor = Executors.newSingleThreadExecutor();
        Future<?> future = executor.submit(() -> executePipeline(message.analysisId(), job.getId()));
        try {
            future.get(properties.getJobTimeoutSeconds(), TimeUnit.SECONDS);
        } catch (TimeoutException ex) {
            future.cancel(true);
            markFailed(job.getId(), "TIMEOUT", "Understanding job timed out after " + properties.getJobTimeoutSeconds() + "s");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            markFailed(job.getId(), "INTERRUPTED", "Understanding job interrupted");
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            logger.error("Understanding job failed: analysisId={}, jobId={}", message.analysisId(), job.getId(), cause);
            markFailed(job.getId(), "INTERNAL_ERROR", truncate(cause.getMessage(), 500));
        } finally {
            executor.shutdownNow();
        }
    }

    private void executePipeline(Long analysisId, Long jobId) {
        Analysis analysis = analysisRepository.findWithRepositoryById(analysisId)
                .orElseThrow(() -> new ResourceNotFoundException("Analysis not found: " + analysisId));

        Path tempWorkspace = null;
        try {
            Files.createDirectories(workspaceBaseDir);
            tempWorkspace = Files.createTempDirectory(workspaceBaseDir, "understanding-" + analysisId + "-");

            GitHubRepository repo = analysis.getRepository();
            String token = resolveAccessToken(repo.getUser());
            gitService.cloneRepository(repo.getCloneUrl(), tempWorkspace.toString(), token);

            PipelineOutcome outcome = runStaticPipeline(analysis, tempWorkspace);
            if (outcome.errorCode() != null) {
                markFailed(jobId, outcome.errorCode(), outcome.errorMessage());
                return;
            }
            markCompleted(jobId, outcome.stats(), outcome.warnings());
        } catch (Exception ex) {
            throw new IllegalStateException(ex.getMessage(), ex);
        } finally {
            cleanupWorkspace(tempWorkspace);
        }
    }

    /**
     * Runs the static parsing, classification, extraction, and persistence pipeline
     * on an already-checked-out repository directory. Exposed package-private for tests.
     */
    public PipelineOutcome runStaticPipeline(Analysis analysis, Path repoRoot) throws IOException {
        SourceRootDiscovery.DiscoveryResult discovery = sourceRootDiscovery.discover(
                repoRoot,
                properties.getMaxFiles(),
                properties.getMaxFileBytes()
        );

        if (discovery.sourceRoots().isEmpty() || discovery.javaFiles().isEmpty()) {
            return new PipelineOutcome(
                    "NO_JAVA_SOURCES",
                    "No src/main/java Java sources were found in this repository.",
                    null,
                    List.of()
            );
        }

        List<String> warnings = new ArrayList<>();
        if (discovery.fileLimitReached()) {
            warnings.add("FILE_LIMIT_REACHED");
        }

        JavaParser parser = parserFactory.createParser(discovery.sourceRoots());
        ClassIndex index = new ClassIndex();
        index.index(repoRoot, discovery.javaFiles(), parser);

        if (index.getFilesParsed() == 0) {
            return new PipelineOutcome(
                    "NO_PARSEABLE_FILES",
                    "All discovered Java files failed to parse.",
                    new JobStats(0, discovery.filesSkipped(), 0, 0, 0, 0, index.getParseErrors()),
                    warnings
            );
        }

        layerClassifier.classifyAll(index);
        moduleResolver.resolveAll(index);
        InterfaceCollapser.CollapseResult collapseResult = interfaceCollapser.collapse(index, layerClassifier);
        List<InjectionExtractor.InjectionEdge> injections = injectionExtractor.extract(index, collapseResult);

        kafkaExtractor.loadContext(repoRoot, index);
        List<EndpointExtractor.ExtractedEndpoint> endpoints = endpointExtractor.extract(index, collapseResult);
        CallExtractor.ExtractionResult callResult = callExtractor.extract(index, collapseResult, layerClassifier, kafkaExtractor);
        List<KafkaExtractor.KafkaConsumeEdge> kafkaConsumers = kafkaExtractor.extractConsumers(index, collapseResult);
        Map<String, String> repoToTable = tableResolver.resolveRepositoryTables(index, layerClassifier);

        if (callResult.totalCalls() > 0 && ((double) callResult.unresolvedCalls() / callResult.totalCalls()) > 0.5) {
            warnings.add("LOW_RESOLUTION");
        }

        GraphBuilder.BuildStats buildStats = graphBuilder.persistGraph(
                analysis,
                index,
                collapseResult,
                injections,
                endpoints,
                callResult.events(),
                kafkaConsumers,
                repoToTable
        );
        JobStats stats = new JobStats(
                index.getFilesParsed(),
                discovery.filesSkipped(),
                buildStats.classes(),
                buildStats.endpoints(),
                buildStats.edges(),
                callResult.unresolvedCalls(),
                index.getParseErrors()
        );

        return new PipelineOutcome(null, null, stats, warnings);
    }

    public record PipelineOutcome(
            String errorCode,
            String errorMessage,
            JobStats stats,
            List<String> warnings
    ) {}

    private void markCompleted(Long jobId, JobStats stats, List<String> warnings) {
        UnderstandingJobEntity job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        job.setStatus(UnderstandingJobStatus.COMPLETED);
        job.setErrorCode(null);
        job.setErrorMessage(null);
        job.setStats(toJson(stats));
        job.setWarnings(toJson(warnings));
        job.setFinishedAt(Instant.now());
        jobRepository.save(job);
    }

    private void markFailed(Long jobId, String errorCode, String errorMessage) {
        UnderstandingJobEntity job = jobRepository.findById(jobId).orElse(null);
        if (job == null) {
            return;
        }
        job.setStatus(UnderstandingJobStatus.FAILED);
        job.setErrorCode(truncate(errorCode, 40));
        job.setErrorMessage(truncate(errorMessage, 500));
        job.setFinishedAt(Instant.now());
        jobRepository.save(job);
    }

    private String resolveAccessToken(User owner) {
        if (owner != null && owner.getGithubAccessToken() != null && !owner.getGithubAccessToken().isBlank()) {
            return owner.getGithubAccessToken();
        }
        return fallbackToken != null && !fallbackToken.isBlank() ? fallbackToken : null;
    }

    private void cleanupWorkspace(Path workspaceDir) {
        if (workspaceDir == null || !Files.exists(workspaceDir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(workspaceDir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }

    private String toJson(Object value) {
        if (value == null) {
            return null;
        }
        return JSON_MAPPER.writeValueAsString(value);
    }

    private String truncate(String s, int maxLen) {
        if (s == null) {
            return null;
        }
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
