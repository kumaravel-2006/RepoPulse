package com.repopulse.understanding.api;

import com.repopulse.understanding.architecture.ArchitectureDto;
import com.repopulse.understanding.architecture.ArchitectureService;
import com.repopulse.understanding.flow.FlowDto;
import com.repopulse.understanding.flow.FlowService;
import com.repopulse.understanding.job.UnderstandingJobEntity;
import com.repopulse.understanding.job.UnderstandingJobService;
import com.repopulse.understanding.job.UnderstandingJobStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/api/analyses/{analysisId}")
public class UnderstandingController {

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    public record JobStartResponse(Long jobId, UnderstandingJobStatus status) {}

    public record JobStatusResponse(
            Long jobId,
            UnderstandingJobStatus status,
            String errorCode,
            String errorMessage,
            UnderstandingJobService.JobStats stats,
            List<String> warnings,
            Instant finishedAt
    ) {}

    private final UnderstandingJobService jobService;
    private final ArchitectureService architectureService;
    private final FlowService flowService;

    public UnderstandingController(
            UnderstandingJobService jobService,
            ArchitectureService architectureService,
            FlowService flowService) {
        this.jobService = jobService;
        this.architectureService = architectureService;
        this.flowService = flowService;
    }

    @PostMapping("/understanding")
    public ResponseEntity<JobStartResponse> startUnderstanding(
            @PathVariable Long analysisId,
            @RequestParam(defaultValue = "false") boolean force) {

        UnderstandingJobService.JobTriggerResult result = jobService.triggerUnderstanding(analysisId, force);
        JobStartResponse body = new JobStartResponse(result.job().getId(), result.job().getStatus());
        if (result.alreadyCompleted()) {
            return ResponseEntity.ok(body);
        }
        return ResponseEntity.accepted().body(body);
    }

    @GetMapping("/understanding/status")
    public ResponseEntity<JobStatusResponse> getUnderstandingStatus(@PathVariable Long analysisId) {
        UnderstandingJobEntity job = jobService.getLatestStatus(analysisId);
        if (job == null) {
            return ResponseEntity.ok(new JobStatusResponse(
                    null, null, null, null, null, List.of(), null
            ));
        }

        UnderstandingJobService.JobStats stats = parseStats(job.getStats());
        List<String> warnings = parseWarnings(job.getWarnings());
        return ResponseEntity.ok(new JobStatusResponse(
                job.getId(),
                job.getStatus(),
                job.getErrorCode(),
                job.getErrorMessage(),
                stats,
                warnings,
                job.getFinishedAt()
        ));
    }

    @GetMapping("/architecture")
    public ResponseEntity<ArchitectureDto.ArchitectureViewResponse> getArchitecture(
            @PathVariable Long analysisId,
            @RequestParam(defaultValue = "AUTO") ArchitectureDto.Granularity granularity,
            @RequestParam(defaultValue = "false") boolean includeDto,
            @RequestParam(defaultValue = "false") boolean includeConfig,
            @RequestParam(defaultValue = "false") boolean includeUtil,
            @RequestParam(defaultValue = "false") boolean includeEntity) {

        ArchitectureDto.RequestOptions options = new ArchitectureDto.RequestOptions(
                granularity,
                includeDto,
                includeConfig,
                includeUtil,
                includeEntity
        );
        return ResponseEntity.ok(architectureService.getArchitecture(analysisId, options));
    }

    @GetMapping("/endpoints")
    public ResponseEntity<FlowDto.EndpointsResponse> listEndpoints(@PathVariable Long analysisId) {
        return ResponseEntity.ok(flowService.listEndpoints(analysisId));
    }

    @GetMapping("/flow")
    public ResponseEntity<FlowDto.FlowViewResponse> getFlow(
            @PathVariable Long analysisId,
            @RequestParam Long endpointId,
            @RequestParam(required = false) Integer maxDepth,
            @RequestParam(defaultValue = "false") boolean includeUtil,
            @RequestParam(defaultValue = "true") boolean includeAsync) {
        return ResponseEntity.ok(flowService.getFlow(analysisId, endpointId, maxDepth, includeUtil, includeAsync));
    }

    private UnderstandingJobService.JobStats parseStats(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return JSON_MAPPER.readValue(json, UnderstandingJobService.JobStats.class);
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private List<String> parseWarnings(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return JSON_MAPPER.readValue(json, new TypeReference<>() {});
        } catch (RuntimeException ex) {
            return List.of();
        }
    }
}
