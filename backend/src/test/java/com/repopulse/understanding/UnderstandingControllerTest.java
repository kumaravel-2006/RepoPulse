package com.repopulse.understanding;

import com.repopulse.understanding.api.UnderstandingController;
import com.repopulse.understanding.architecture.ArchitectureDto;
import com.repopulse.understanding.architecture.ArchitectureService;
import com.repopulse.understanding.architecture.UnderstandingNotReadyException;
import com.repopulse.understanding.job.UnderstandingJobEntity;
import com.repopulse.understanding.job.UnderstandingJobService;
import com.repopulse.understanding.job.UnderstandingJobStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UnderstandingController.class)
class UnderstandingControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UnderstandingJobService jobService;

    @MockitoBean
    private ArchitectureService architectureService;

    @Test
    void shouldReturn202WhenJobStartedAnd200WhenAlreadyCompleted() throws Exception {
        UnderstandingJobEntity pending = new UnderstandingJobEntity();
        pending.setStatus(UnderstandingJobStatus.PENDING);

        when(jobService.triggerUnderstanding(42L, false))
                .thenReturn(new UnderstandingJobService.JobTriggerResult(pending, false));

        mockMvc.perform(post("/api/analyses/42/understanding"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.status").value("PENDING"));

        UnderstandingJobEntity completed = new UnderstandingJobEntity();
        completed.setStatus(UnderstandingJobStatus.COMPLETED);
        when(jobService.triggerUnderstanding(42L, false))
                .thenReturn(new UnderstandingJobService.JobTriggerResult(completed, true));

        mockMvc.perform(post("/api/analyses/42/understanding"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
    }

    @Test
    void shouldReturn409WhenArchitectureRequestedBeforeCompletion() throws Exception {
        when(architectureService.getArchitecture(eq(42L), any()))
                .thenThrow(new UnderstandingNotReadyException("Understanding job is PENDING"));

        mockMvc.perform(get("/api/analyses/42/architecture"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("UNDERSTANDING_NOT_READY"));
    }

    @Test
    void shouldReturn200WithArchitectureView() throws Exception {
        ArchitectureDto.ArchitectureViewResponse response = new ArchitectureDto.ArchitectureViewResponse(
                42L,
                ArchitectureDto.Granularity.CLASS,
                "flowchart LR\n  n1[\"OrderController\"]",
                List.of(new ArchitectureDto.ExplanationSection("Overview", "This repository has 1 application class.")),
                List.of(),
                List.of(),
                List.of(),
                List.of()
        );
        when(architectureService.getArchitecture(eq(42L), any())).thenReturn(response);

        mockMvc.perform(get("/api/analyses/42/architecture"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisId").value(42))
                .andExpect(jsonPath("$.granularity").value("CLASS"))
                .andExpect(jsonPath("$.mermaid").value("flowchart LR\n  n1[\"OrderController\"]"));
    }
}
