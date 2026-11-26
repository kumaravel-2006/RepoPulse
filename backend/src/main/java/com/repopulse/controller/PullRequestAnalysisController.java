package com.repopulse.controller;

import com.repopulse.dto.PullRequestAnalysisResponse;
import com.repopulse.entity.PullRequestAnalysis;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.GitHubRepositoryRepository;
import com.repopulse.service.PullRequestPersistenceService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/pull-requests")
public class PullRequestAnalysisController {

    private final GitHubRepositoryRepository repositoryRepository;
    private final PullRequestPersistenceService persistenceService;

    public PullRequestAnalysisController(
            GitHubRepositoryRepository repositoryRepository,
            PullRequestPersistenceService persistenceService) {

        this.repositoryRepository = repositoryRepository;
        this.persistenceService = persistenceService;
    }

    @GetMapping("/analyses/{prAnalysisId}")
    public ResponseEntity<PullRequestAnalysisResponse> getPullRequestAnalysis(
            @PathVariable Long prAnalysisId) {

        PullRequestAnalysis entity = persistenceService.getAnalysis(prAnalysisId);
        return ResponseEntity.ok(
                PullRequestAnalysisResponse.from(
                        entity,
                        entity.getRepository().getId(),
                        entity.getRepository().getFullName()
                )
        );
    }

    @GetMapping("/repositories/{repositoryId}")
    public ResponseEntity<List<PullRequestAnalysisResponse>> getRepositoryPullRequestAnalyses(
            @PathVariable Long repositoryId) {

        if (!repositoryRepository.existsById(repositoryId)) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }

        List<PullRequestAnalysisResponse> responses = persistenceService
                .getAnalysesForRepository(repositoryId)
                .stream()
                .map(entity -> PullRequestAnalysisResponse.from(
                        entity,
                        entity.getRepository().getId(),
                        entity.getRepository().getFullName()
                ))
                .toList();

        return ResponseEntity.ok(responses);
    }

    @GetMapping("/repositories/{repositoryId}/{prNumber}")
    public ResponseEntity<List<PullRequestAnalysisResponse>> getPullRequestAnalyses(
            @PathVariable Long repositoryId,
            @PathVariable int prNumber) {

        if (!repositoryRepository.existsById(repositoryId)) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }

        List<PullRequestAnalysisResponse> responses = persistenceService
                .getAnalysesForPullRequest(repositoryId, prNumber)
                .stream()
                .map(entity -> PullRequestAnalysisResponse.from(
                        entity,
                        entity.getRepository().getId(),
                        entity.getRepository().getFullName()
                ))
                .toList();

        return ResponseEntity.ok(responses);
    }
}
