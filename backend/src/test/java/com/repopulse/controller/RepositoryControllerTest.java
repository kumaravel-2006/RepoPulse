package com.repopulse.controller;

import com.repopulse.client.GitHubApiClient;
import com.repopulse.dto.CommitInfo;
import com.repopulse.dto.PushEventResponse;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.entity.User;
import com.repopulse.exception.GlobalExceptionHandler;
import com.repopulse.repository.GitHubRepositoryRepository;
import com.repopulse.repository.UserRepository;
import com.repopulse.service.GitHubRepositoryService;
import com.repopulse.service.GitService;
import com.repopulse.service.PushEventService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(RepositoryController.class)
@Import(GlobalExceptionHandler.class)
class RepositoryControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GitHubRepositoryRepository repositoryRepository;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private GitHubRepositoryService githubRepositoryService;

    @MockitoBean
    private GitService gitService;

    @MockitoBean
    private GitHubApiClient gitHubApiClient;

    @MockitoBean
    private PushEventService pushEventService;

    @Test
    void shouldListAndGetRepositoriesAndSync() throws Exception {
        User user = new User();
        ReflectionTestUtils.setField(user, "id", 1L);
        user.setUsername("svkum");
        user.setGithubAccessToken("gho_token");

        GitHubRepository repo = new GitHubRepository();
        ReflectionTestUtils.setField(repo, "id", 5L);
        repo.setGithubId(1001L);
        repo.setName("repopulse");
        repo.setFullName("svkum/repopulse");
        repo.setCloneUrl("https://github.com/svkum/repopulse.git");
        repo.setDefaultBranch("main");
        repo.setUser(user);
        repo.setCreatedAt(Instant.now());
        repo.setUpdatedAt(Instant.now());

        when(repositoryRepository.findAllWithUserOrderByUpdatedAtDesc()).thenReturn(List.of(repo));
        when(repositoryRepository.findWithUserById(5L)).thenReturn(Optional.of(repo));
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(githubRepositoryService.saveRepositories("gho_token", user)).thenReturn(2);

        mockMvc.perform(get("/api/repositories"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(5))
                .andExpect(jsonPath("$[0].fullName").value("svkum/repopulse"))
                .andExpect(jsonPath("$[0].ownerUsername").value("svkum"));

        mockMvc.perform(get("/api/repositories/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("repopulse"));

        mockMvc.perform(post("/api/repositories/sync?userId=1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.newRepositoriesSaved").value(2));

        when(gitHubApiClient.getRepositoryBranches("gho_token", "svkum", "repopulse"))
                .thenReturn(List.of("main", "dev"));
        when(gitHubApiClient.getRepositoryCommits("gho_token", "svkum", "repopulse", null))
                .thenReturn(List.of(new CommitInfo("abc123", "svkum", "init", Instant.now())));
        when(gitHubApiClient.compareCommits("gho_token", "svkum", "repopulse", "111", "222"))
                .thenReturn(List.of("MODIFIED : App.java"));
        when(repositoryRepository.existsById(5L)).thenReturn(true);
        when(pushEventService.getPushEvents(5L)).thenReturn(List.of(
                new PushEventResponse(1L, 5L, "svkum/repopulse", "refs/heads/main",
                        "111", "222", "svkum", null, 1, "init", List.of(), Instant.now(), Instant.now())
        ));

        mockMvc.perform(get("/api/repositories/5/branches"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("main"));

        mockMvc.perform(get("/api/repositories/5/commits"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].hash").value("abc123"));

        mockMvc.perform(get("/api/repositories/5/diff?oldCommit=111&newCommit=222"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0]").value("MODIFIED : App.java"));

        mockMvc.perform(get("/api/repositories/5/pushes"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].refName").value("refs/heads/main"));
    }
}
