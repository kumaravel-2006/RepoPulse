package com.repopulse.controller;

import com.repopulse.client.GitHubApiClient;
import com.repopulse.config.GitHubOAuthConfig;
import com.repopulse.dto.UserResponse;
import com.repopulse.entity.User;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.repository.UserRepository;
import com.repopulse.service.GitHubOAuthService;
import com.repopulse.service.GitHubRepositoryService;
import com.repopulse.service.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

@RestController
public class GitHubAuthController {

    private final GitHubOAuthConfig githubOAuthConfig;
    private final GitHubOAuthService githubOAuthService;
    private final GitHubApiClient githubApiClient;
    private final UserService userService;
    private final UserRepository userRepository;
    private final GitHubRepositoryService githubRepositoryService;
    private final String frontendUrl;

    public GitHubAuthController(
            GitHubOAuthConfig githubOAuthConfig,
            GitHubOAuthService githubOAuthService,
            GitHubApiClient githubApiClient,
            UserService userService,
            UserRepository userRepository,
            GitHubRepositoryService githubRepositoryService,
            @Value("${repopulse.frontend.url:http://localhost:5173}") String frontendUrl) {

        this.githubOAuthConfig = githubOAuthConfig;
        this.githubOAuthService = githubOAuthService;
        this.githubApiClient = githubApiClient;
        this.userService = userService;
        this.userRepository = userRepository;
        this.githubRepositoryService = githubRepositoryService;
        this.frontendUrl = frontendUrl;
    }

    @GetMapping("/api/auth/github")
    public ResponseEntity<Void> githubLogin() {

        String githubUrl =
                "https://github.com/login/oauth/authorize"
                        + "?client_id=" + githubOAuthConfig.getClientId()
                        + "&redirect_uri=" + githubOAuthConfig.getRedirectUri()
                        + "&scope=read:user%20repo";

        return ResponseEntity
                .status(HttpStatus.FOUND)
                .location(URI.create(githubUrl))
                .build();
    }

    @GetMapping("/api/auth/github/callback")
    public ResponseEntity<Void> githubCallback(
            @RequestParam("code") String code) {

        String accessToken =
                githubOAuthService.exchangeCodeForToken(code);

        Map<String, Object> githubUser =
                githubApiClient.getAuthenticatedUser(accessToken);

        User user =
                userService.saveOrGetUser(githubUser, accessToken);

        int savedCount =
                githubRepositoryService.saveRepositories(
                        accessToken,
                        user);

        URI redirectUri = UriComponentsBuilder.fromUriString(frontendUrl)
                .queryParam("auth", "success")
                .queryParam("userId", user.getId())
                .queryParam("username", user.getUsername())
                .queryParam("reposSaved", savedCount)
                .build()
                .encode()
                .toUri();

        return ResponseEntity
                .status(HttpStatus.FOUND)
                .location(redirectUri)
                .build();
    }

    @GetMapping("/api/auth/me")
    public ResponseEntity<UserResponse> getCurrentUser(
            @RequestParam(required = false) Long userId) {

        User user = (userId != null)
                ? userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + userId))
                : userRepository.findTopByOrderByIdDesc()
                .orElseThrow(() -> new ResourceNotFoundException("No GitHub user connected yet"));

        return ResponseEntity.ok(UserResponse.from(user));
    }
}