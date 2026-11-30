package com.repopulse.controller;

import com.repopulse.client.GitHubApiClient;
import com.repopulse.dto.CommitInfo;
import com.repopulse.dto.PushEventResponse;
import com.repopulse.dto.RepositoryResponse;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.User;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.GitHubRepositoryRepository;
import com.repopulse.repository.UserRepository;
import com.repopulse.service.GitHubRepositoryService;
import com.repopulse.service.GitService;
import com.repopulse.service.PushEventService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/repositories")
public class RepositoryController {

    private final GitHubRepositoryRepository repositoryRepository;
    private final UserRepository userRepository;
    private final GitHubRepositoryService githubRepositoryService;
    private final GitService gitService;
    private final GitHubApiClient gitHubApiClient;
    private final PushEventService pushEventService;
    private final String fallbackToken;

    public RepositoryController(
            GitHubRepositoryRepository repositoryRepository,
            UserRepository userRepository,
            GitHubRepositoryService githubRepositoryService,
            GitService gitService,
            GitHubApiClient gitHubApiClient,
            PushEventService pushEventService,
            @Value("${github.webhook.token:}") String fallbackToken) {

        this.repositoryRepository = repositoryRepository;
        this.userRepository = userRepository;
        this.githubRepositoryService = githubRepositoryService;
        this.gitService = gitService;
        this.gitHubApiClient = gitHubApiClient;
        this.pushEventService = pushEventService;
        this.fallbackToken = fallbackToken;
    }

    @GetMapping
    public ResponseEntity<List<RepositoryResponse>> getRepositories(
            @RequestParam(required = false) Long userId) {

        List<GitHubRepository> repositories = (userId != null)
                ? repositoryRepository.findByUserIdWithUserOrderByUpdatedAtDesc(userId)
                : repositoryRepository.findAllWithUserOrderByUpdatedAtDesc();

        return ResponseEntity.ok(
                repositories.stream()
                        .map(RepositoryResponse::from)
                        .toList()
        );
    }

    @GetMapping("/{repositoryId}")
    public ResponseEntity<RepositoryResponse> getRepository(
            @PathVariable Long repositoryId) {

        GitHubRepository repository = repositoryRepository.findWithUserById(repositoryId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Repository not found: " + repositoryId
                ));

        return ResponseEntity.ok(RepositoryResponse.from(repository));
    }

    @PostMapping("/sync")
    public ResponseEntity<Map<String, Object>> syncRepositories(
            @RequestParam Long userId) {

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId));

        if (user.getGithubAccessToken() == null || user.getGithubAccessToken().isBlank()) {
            throw new IllegalArgumentException(
                    "GitHub access token is missing for user " + user.getUsername() + "; reconnect GitHub OAuth"
            );
        }

        int savedCount = githubRepositoryService.saveRepositories(
                user.getGithubAccessToken(),
                user
        );

        return ResponseEntity.ok(Map.of(
                "userId", user.getId(),
                "username", user.getUsername(),
                "newRepositoriesSaved", savedCount
        ));
    }

    @GetMapping("/{repositoryId}/branches")
    public ResponseEntity<List<String>> getBranches(
            @PathVariable Long repositoryId) throws Exception {

        GitHubRepository repository = findRepository(repositoryId);
        String[] ownerAndRepo = splitFullName(repository.getFullName());
        try {
            return ResponseEntity.ok(
                    gitHubApiClient.getRepositoryBranches(
                            resolveToken(repository),
                            ownerAndRepo[0],
                            ownerAndRepo[1]
                    )
            );
        } catch (Exception ex) {
            Path localPath = Path.of("repo-test-" + repositoryId);
            if (Files.isDirectory(localPath)) {
                return ResponseEntity.ok(gitService.readBranches(localPath.toString()));
            }
            throw ex;
        }
    }

    @GetMapping("/{repositoryId}/commits")
    public ResponseEntity<List<CommitInfo>> getCommits(
            @PathVariable Long repositoryId,
            @RequestParam(required = false) String branch) throws Exception {

        GitHubRepository repository = findRepository(repositoryId);
        String[] ownerAndRepo = splitFullName(repository.getFullName());
        try {
            return ResponseEntity.ok(
                    gitHubApiClient.getRepositoryCommits(
                            resolveToken(repository),
                            ownerAndRepo[0],
                            ownerAndRepo[1],
                            branch
                    )
            );
        } catch (Exception ex) {
            Path localPath = Path.of("repo-test-" + repositoryId);
            if (Files.isDirectory(localPath)) {
                return ResponseEntity.ok(gitService.readCommits(localPath.toString()));
            }
            throw ex;
        }
    }

    @GetMapping("/{repositoryId}/diff")
    public ResponseEntity<List<String>> getDiff(
            @PathVariable Long repositoryId,
            @RequestParam String oldCommit,
            @RequestParam String newCommit) throws Exception {

        GitHubRepository repository = findRepository(repositoryId);
        String[] ownerAndRepo = splitFullName(repository.getFullName());
        try {
            return ResponseEntity.ok(
                    gitHubApiClient.compareCommits(
                            resolveToken(repository),
                            ownerAndRepo[0],
                            ownerAndRepo[1],
                            oldCommit,
                            newCommit
                    )
            );
        } catch (Exception ex) {
            Path localPath = Path.of("repo-test-" + repositoryId);
            if (Files.isDirectory(localPath)) {
                return ResponseEntity.ok(
                        gitService.readDiff(localPath.toString(), oldCommit, newCommit)
                );
            }
            throw ex;
        }
    }

    @GetMapping("/{repositoryId}/pushes")
    public ResponseEntity<List<PushEventResponse>> getPushEvents(
            @PathVariable Long repositoryId) {

        if (!repositoryRepository.existsById(repositoryId)) {
            throw new ResourceNotFoundException("Repository not found: " + repositoryId);
        }

        return ResponseEntity.ok(pushEventService.getPushEvents(repositoryId));
    }

    private GitHubRepository findRepository(Long repositoryId) {
        return repositoryRepository.findWithUserById(repositoryId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Repository not found: " + repositoryId
                ));
    }

    private String resolveToken(GitHubRepository repository) {
        if (repository.getUser() != null
                && repository.getUser().getGithubAccessToken() != null
                && !repository.getUser().getGithubAccessToken().isBlank()) {
            return repository.getUser().getGithubAccessToken();
        }
        return (fallbackToken != null && !fallbackToken.isBlank()) ? fallbackToken : null;
    }

    private String[] splitFullName(String fullName) {
        if (fullName == null || !fullName.contains("/")) {
            throw new IllegalArgumentException("Invalid repository fullName: " + fullName);
        }
        return fullName.split("/", 2);
    }
}
