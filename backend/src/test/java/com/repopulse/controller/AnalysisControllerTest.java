package com.repopulse.controller;

import com.repopulse.dto.AnalysisJob;
import com.repopulse.entity.Analysis;
import com.repopulse.entity.AnalysisStatus;
import com.repopulse.entity.GitHubRepository;
import com.repopulse.exception.GlobalExceptionHandler;
import com.repopulse.exception.ResourceNotFoundException;
import com.repopulse.kafka.AnalysisKafkaProducer;
import com.repopulse.repository.GitHubRepositoryRepository;
import com.repopulse.service.AnalysisPersistenceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.KafkaException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AnalysisController.class)
@Import(GlobalExceptionHandler.class)
class AnalysisControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private GitHubRepositoryRepository repositoryRepository;

    @MockitoBean
    private AnalysisPersistenceService analysisPersistenceService;

    @MockitoBean
    private AnalysisKafkaProducer analysisKafkaProducer;

    @Test
    void triggerAnalysisShouldCreatePendingRecordPublishJobAndReturnAccepted() throws Exception {
        GitHubRepository repo = new GitHubRepository();
        ReflectionTestUtils.setField(repo, "id", 5L);
        repo.setFullName("owner/repopulse");

        Analysis pending = new Analysis();
        ReflectionTestUtils.setField(pending, "id", 42L);
        pending.setRepository(repo);
        pending.setStatus(AnalysisStatus.PENDING);

        when(repositoryRepository.findById(5L)).thenReturn(Optional.of(repo));
        when(analysisPersistenceService.createPendingAnalysis(repo)).thenReturn(pending);

        mockMvc.perform(post("/api/analyses/repositories/5"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.analysisId").value(42))
                .andExpect(jsonPath("$.repositoryId").value(5))
                .andExpect(jsonPath("$.repositoryFullName").value("owner/repopulse"))
                .andExpect(jsonPath("$.status").value("PENDING"));

        verify(analysisKafkaProducer).sendAnalysisJob(new AnalysisJob(42L, 5L));
    }

    @Test
    void triggerAnalysisShouldMarkFailedWhenKafkaPublishFails() throws Exception {
        GitHubRepository repo = new GitHubRepository();
        ReflectionTestUtils.setField(repo, "id", 5L);
        repo.setFullName("owner/repopulse");

        Analysis pending = new Analysis();
        ReflectionTestUtils.setField(pending, "id", 42L);
        pending.setRepository(repo);
        pending.setStatus(AnalysisStatus.PENDING);

        when(repositoryRepository.findById(5L)).thenReturn(Optional.of(repo));
        when(analysisPersistenceService.createPendingAnalysis(repo)).thenReturn(pending);
        doThrow(new KafkaException("Kafka unavailable"))
                .when(analysisKafkaProducer)
                .sendAnalysisJob(any(AnalysisJob.class));

        mockMvc.perform(post("/api/analyses/repositories/5"))
                .andExpect(status().isInternalServerError());

        verify(analysisPersistenceService).markFailedIfNotTerminal(eq(42L), anyString());
    }

    @Test
    void triggerAnalysisShouldReturnNotFoundWhenRepositoryMissing() throws Exception {
        when(repositoryRepository.findById(999L)).thenReturn(Optional.empty());

        mockMvc.perform(post("/api/analyses/repositories/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));

        verify(analysisKafkaProducer, never()).sendAnalysisJob(any());
    }

    @Test
    void getAnalysisAndListAnalysesShouldReturnPersistedState() throws Exception {
        GitHubRepository repo = new GitHubRepository();
        ReflectionTestUtils.setField(repo, "id", 5L);
        repo.setFullName("owner/repopulse");

        Analysis completed = new Analysis();
        ReflectionTestUtils.setField(completed, "id", 42L);
        completed.setRepository(repo);
        completed.setStatus(AnalysisStatus.COMPLETED);
        completed.setTotalFiles(12);
        completed.setComplexityRisk(28.5);

        when(analysisPersistenceService.getAnalysisWithRepository(42L)).thenReturn(completed);
        when(repositoryRepository.existsById(5L)).thenReturn(true);
        when(analysisPersistenceService.getAnalysesForRepository(5L, null)).thenReturn(List.of(completed));
        when(analysisPersistenceService.getAnalysesForRepository(5L, AnalysisStatus.COMPLETED))
                .thenReturn(List.of(completed));
        when(analysisPersistenceService.getLatestAnalysisForRepository(5L)).thenReturn(completed);
        when(analysisPersistenceService.getAnalyses(AnalysisStatus.COMPLETED)).thenReturn(List.of(completed));

        mockMvc.perform(get("/api/analyses/42"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisId").value(42))
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.totalFiles").value(12))
                .andExpect(jsonPath("$.complexityRisk").value(28.5));

        mockMvc.perform(get("/api/analyses/42/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisId").value(42))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(get("/api/analyses/repositories/5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].analysisId").value(42))
                .andExpect(jsonPath("$[0].status").value("COMPLETED"));

        mockMvc.perform(get("/api/analyses/repositories/5?status=COMPLETED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].analysisId").value(42));

        mockMvc.perform(get("/api/analyses/repositories/5/latest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisId").value(42))
                .andExpect(jsonPath("$.status").value("COMPLETED"));

        mockMvc.perform(get("/api/analyses?status=COMPLETED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].analysisId").value(42));

        when(analysisPersistenceService.getAnalysisWithRepository(999L))
                .thenThrow(new ResourceNotFoundException("Analysis not found: 999"));

        mockMvc.perform(get("/api/analyses/999"))
                .andExpect(status().isNotFound());
    }
}
