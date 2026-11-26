package com.repopulse.kafka;

import com.repopulse.config.KafkaConfig;
import com.repopulse.dto.PullRequestAnalysisJob;
import com.repopulse.service.PullRequestWorkerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
public class PullRequestKafkaConsumer {

    private static final Logger logger =
            LoggerFactory.getLogger(PullRequestKafkaConsumer.class);

    private final PullRequestWorkerService workerService;

    public PullRequestKafkaConsumer(PullRequestWorkerService workerService) {
        this.workerService = workerService;
    }

    @KafkaListener(
            topics = "${repopulse.kafka.pr-analysis-topic:" + KafkaConfig.PR_ANALYSIS_TOPIC + "}",
            groupId = "${spring.kafka.consumer.group-id:repopulse-analysis-workers}",
            containerFactory = "prKafkaListenerContainerFactory"
    )
    public void consume(PullRequestAnalysisJob job) {
        logger.info(
                "Received PR analysis job from Kafka: prAnalysisId={}, repoId={}, prNumber={}, headSha={}",
                job != null ? job.prAnalysisId() : null,
                job != null ? job.repositoryId() : null,
                job != null ? job.prNumber() : null,
                job != null ? job.headSha() : null
        );

        workerService.process(job);
    }
}
