package com.repopulse.client;

import com.repopulse.dto.CommitInfo;
import com.repopulse.dto.PullRequestChangedFile;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Component
public class GitHubApiClient {

    private final RestClient restClient;

    public GitHubApiClient() {
        this.restClient = RestClient.builder()
                .baseUrl("https://api.github.com")
                .defaultHeader("User-Agent", "RepoPulse")
                .defaultHeader("X-GitHub-Api-Version", "2022-11-28")
                .build();
    }

    public Map<String, Object> getAuthenticatedUser(String accessToken) {

        return restClient
                .get()
                .uri("/user")
                .header("Authorization", "Bearer " + accessToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(Map.class);
    }

    public List<Map<String, Object>> getRepositories(String accessToken) {

        return restClient
                .get()
                .uri("/user/repos")
                .header("Authorization", "Bearer " + accessToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(List.class);
    }

    public Map<String, Object> getRepository(
            String accessToken,
            String owner,
            String repositoryName) {

        return restClient
                .get()
                .uri("/repos/{owner}/{repo}", owner, repositoryName)
                .header("Authorization", "Bearer " + accessToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(Map.class);
    }

    @SuppressWarnings("unchecked")
    public List<PullRequestChangedFile> getPullRequestFiles(
            String accessToken,
            String owner,
            String repositoryName,
            int prNumber) {

        RestClient.RequestHeadersSpec<?> request = restClient
                .get()
                .uri("/repos/{owner}/{repo}/pulls/{prNumber}/files?per_page=100",
                        owner, repositoryName, prNumber)
                .accept(MediaType.APPLICATION_JSON);

        if (accessToken != null && !accessToken.isBlank()) {
            request = request.header("Authorization", "Bearer " + accessToken);
        }

        List<Map<String, Object>> files = request.retrieve().body(List.class);
        if (files == null) {
            return List.of();
        }

        return files.stream()
                .map(entry -> new PullRequestChangedFile(
                        (String) entry.get("filename"),
                        (String) entry.get("status"),
                        entry.get("additions") instanceof Number n ? n.intValue() : 0,
                        entry.get("deletions") instanceof Number n ? n.intValue() : 0
                ))
                .toList();
    }

    @SuppressWarnings("unchecked")
    public String upsertPullRequestComment(
            String accessToken,
            String owner,
            String repositoryName,
            int prNumber,
            String body,
            String marker) {

        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalStateException("GitHub access token is required to post PR comments");
        }

        List<Map<String, Object>> existingComments = restClient
                .get()
                .uri("/repos/{owner}/{repo}/issues/{prNumber}/comments?per_page=100",
                        owner, repositoryName, prNumber)
                .header("Authorization", "Bearer " + accessToken)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(List.class);

        Long existingCommentId = null;
        if (existingComments != null && marker != null && !marker.isBlank()) {
            for (Map<String, Object> comment : existingComments) {
                Object commentBody = comment.get("body");
                if (commentBody != null && commentBody.toString().contains(marker)) {
                    Object idValue = comment.get("id");
                    if (idValue instanceof Number n) {
                        existingCommentId = n.longValue();
                        break;
                    }
                }
            }
        }

        Map<String, String> payload = Map.of("body", body);
        Map<String, Object> response;

        if (existingCommentId != null) {
            response = restClient
                    .patch()
                    .uri("/repos/{owner}/{repo}/issues/comments/{commentId}",
                            owner, repositoryName, existingCommentId)
                    .header("Authorization", "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(Map.class);
        } else {
            response = restClient
                    .post()
                    .uri("/repos/{owner}/{repo}/issues/{prNumber}/comments",
                            owner, repositoryName, prNumber)
                    .header("Authorization", "Bearer " + accessToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(Map.class);
        }

        if (response == null) {
            return null;
        }
        Object htmlUrl = response.get("html_url");
        return htmlUrl != null ? htmlUrl.toString() : null;
    }

    @SuppressWarnings("unchecked")
    public List<String> getRepositoryBranches(
            String accessToken,
            String owner,
            String repositoryName) {

        RestClient.RequestHeadersSpec<?> request = restClient
                .get()
                .uri("/repos/{owner}/{repo}/branches?per_page=50", owner, repositoryName)
                .accept(MediaType.APPLICATION_JSON);

        if (accessToken != null && !accessToken.isBlank()) {
            request = request.header("Authorization", "Bearer " + accessToken);
        }

        List<Map<String, Object>> branches = request.retrieve().body(List.class);
        if (branches == null) {
            return List.of();
        }

        return branches.stream()
                .map(branch -> branch.get("name"))
                .filter(name -> name != null)
                .map(Object::toString)
                .toList();
    }

    @SuppressWarnings("unchecked")
    public List<CommitInfo> getRepositoryCommits(
            String accessToken,
            String owner,
            String repositoryName) {

        RestClient.RequestHeadersSpec<?> request = restClient
                .get()
                .uri("/repos/{owner}/{repo}/commits?per_page=30", owner, repositoryName)
                .accept(MediaType.APPLICATION_JSON);

        if (accessToken != null && !accessToken.isBlank()) {
            request = request.header("Authorization", "Bearer " + accessToken);
        }

        List<Map<String, Object>> commits = request.retrieve().body(List.class);
        if (commits == null) {
            return List.of();
        }

        return commits.stream()
                .map(entry -> {
                    String sha = entry.get("sha") != null ? entry.get("sha").toString() : "";
                    Map<String, Object> commitObj = (Map<String, Object>) entry.get("commit");
                    String message = commitObj != null && commitObj.get("message") != null
                            ? commitObj.get("message").toString().lines().findFirst().orElse("")
                            : "";
                    Map<String, Object> authorObj = commitObj != null
                            ? (Map<String, Object>) commitObj.get("author")
                            : null;
                    String author = authorObj != null && authorObj.get("name") != null
                            ? authorObj.get("name").toString()
                            : "Unknown";
                    Instant date = authorObj != null && authorObj.get("date") != null
                            ? Instant.parse(authorObj.get("date").toString())
                            : null;
                    return new CommitInfo(sha, author, message, date);
                })
                .toList();
    }

    @SuppressWarnings("unchecked")
    public List<String> compareCommits(
            String accessToken,
            String owner,
            String repositoryName,
            String base,
            String head) {

        RestClient.RequestHeadersSpec<?> request = restClient
                .get()
                .uri("/repos/{owner}/{repo}/compare/{base}...{head}",
                        owner, repositoryName, base, head)
                .accept(MediaType.APPLICATION_JSON);

        if (accessToken != null && !accessToken.isBlank()) {
            request = request.header("Authorization", "Bearer " + accessToken);
        }

        Map<String, Object> comparison = request.retrieve().body(Map.class);
        if (comparison == null || !(comparison.get("files") instanceof List<?> files)) {
            return List.of();
        }

        return files.stream()
                .filter(Map.class::isInstance)
                .map(item -> (Map<String, Object>) item)
                .map(file -> {
                    String status = file.get("status") != null
                            ? file.get("status").toString().toUpperCase()
                            : "MODIFY";
                    String filename = file.get("filename") != null
                            ? file.get("filename").toString()
                            : "";
                    return status + " : " + filename;
                })
                .toList();
    }
}