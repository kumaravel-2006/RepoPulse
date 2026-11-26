package com.repopulse.controller;

import com.repopulse.dto.AnalysisJob;
import com.repopulse.dto.AnalysisResponse;
import com.repopulse.dto.AnalysisStatusResponse;
import com.repopulse.entity.Analysis;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.kafka.AnalysisKafkaProducer;
import com.repopulse.repository.GitHubRepositoryRepository;
import com.repopulse.service.AnalysisPersistenceService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/analyses")
public class AnalysisController {

    private static final Logger logger =
            LoggerFactory.getLogger(AnalysisController.class);

    private final GitHubRepositoryRepository repositoryRepository;
    private final AnalysisPersistenceService analysisPersistenceService;
    private final AnalysisKafkaProducer analysisKafkaProducer;

    public AnalysisController(
            GitHubRepositoryRepository repositoryRepository,
            AnalysisPersistenceService analysisPersistenceService,
            AnalysisKafkaProducer analysisKafkaProducer) {

        this.repositoryRepository = repositoryRepository;
        this.analysisPersistenceService = analysisPersistenceService;
        this.analysisKafkaProducer = analysisKafkaProducer;
    }

    @PostMapping("/repositories/{repositoryId}")
    public ResponseEntity<AnalysisResponse> triggerAnalysis(
            @PathVariable Long repositoryId) {

        GitHubRepository repository = repositoryRepository.findById(repositoryId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Repository not found: " + repositoryId
                ));

        Analysis pending = analysisPersistenceService.createPendingAnalysis(repository);

        try {
            analysisKafkaProducer.sendAnalysisJob(
                    new AnalysisJob(pending.getId(), repository.getId())
            );
        } catch (RuntimeException ex) {
            logger.error(
                    "Failed to enqueue analysis job: analysisId={}, repositoryId={}",
                    pending.getId(),
                    repository.getId(),
                    ex
            );
            analysisPersistenceService.markFailedIfNotTerminal(
                    pending.getId(),
                    "Failed to enqueue analysis job: " + ex.getMessage()
            );
            throw ex;
        }

        return ResponseEntity.accepted().body(
                AnalysisResponse.from(pending, repository.getId(), repository.getFullName())
        );
    }

    @GetMapping
    public ResponseEntity<List<AnalysisResponse>> getAllAnalyses(
            @RequestParam(required = false) AnalysisStatus status) {

        List<AnalysisResponse> responses = analysisPersistenceService
                .getAnalyses(status)
                .stream()
                .map(analysis -> AnalysisResponse.from(
                        analysis,
                        analysis.getRepository().getId(),
                        analysis.getRepository().getFullName()
                ))
                .toList();

        return ResponseEntity.ok(responses);
    }

    @GetMapping("/{analysisId}")
    public ResponseEntity<AnalysisResponse> getAnalysis(
            @PathVariable Long analysisId) {

        Analysis analysis = analysisPersistenceService.getAnalysisWithRepository(analysisId);
        return ResponseEntity.ok(
                AnalysisResponse.from(
                        analysis,
                        analysis.getRepository().getId(),
                        analysis.getRepository().getFullName()
                )
        );
    }

    @GetMapping("/{analysisId}/status")
    public ResponseEntity<AnalysisStatusResponse> getAnalysisStatus(
            @PathVariable Long analysisId) {

        Analysis analysis = analysisPersistenceService.getAnalysisWithRepository(analysisId);
        return ResponseEntity.ok(
                AnalysisStatusResponse.from(
                        analysis,
                        analysis.getRepository().getId(),
                        analysis.getRepository().getFullName()
                )
        );
    }

    @GetMapping("/repositories/{repositoryId}")
    public ResponseEntity<List<AnalysisResponse>> getRepositoryAnalyses(
            @PathVariable Long repositoryId,
            @RequestParam(required = false) AnalysisStatus status) {

        if (!repositoryRepository.existsById(repositoryId)) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }

        List<AnalysisResponse> responses = analysisPersistenceService
                .getAnalysesForRepository(repositoryId, status)
                .stream()
                .map(analysis -> AnalysisResponse.from(
                        analysis,
                        analysis.getRepository().getId(),
                        analysis.getRepository().getFullName()
                ))
                .toList();

        return ResponseEntity.ok(responses);
    }

    @GetMapping("/repositories/{repositoryId}/latest")
    public ResponseEntity<AnalysisResponse> getLatestRepositoryAnalysis(
            @PathVariable Long repositoryId) {

        if (!repositoryRepository.existsById(repositoryId)) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }

        Analysis analysis = analysisPersistenceService.getLatestAnalysisForRepository(repositoryId);
        return ResponseEntity.ok(
                AnalysisResponse.from(
                        analysis,
                        analysis.getRepository().getId(),
                        analysis.getRepository().getFullName()
                )
        );
    }
}
