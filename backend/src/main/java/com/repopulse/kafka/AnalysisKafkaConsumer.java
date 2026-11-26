package com.repopulse.kafka;

import com.repopulse.config.KafkaConfig;
import com.repopulse.dto.AnalysisJob;
import com.repopulse.service.AnalysisWorkerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
public class AnalysisKafkaConsumer {

    private static final Logger logger =
            LoggerFactory.getLogger(AnalysisKafkaConsumer.class);

    private final AnalysisWorkerService analysisWorkerService;

    public AnalysisKafkaConsumer(AnalysisWorkerService analysisWorkerService) {
        this.analysisWorkerService = analysisWorkerService;
    }

    @KafkaListener(
            topics = "${repopulse.kafka.analysis-topic:" + KafkaConfig.ANALYSIS_TOPIC + "}",
            groupId = "${spring.kafka.consumer.group-id:repopulse-analysis-workers}",
            containerFactory = "kafkaListenerContainerFactory"
    )
    public void consume(AnalysisJob job) {
        logger.info(
                "Received analysis job from Kafka: analysisId={}, repositoryId={}",
                job != null ? job.analysisId() : null,
                job != null ? job.repositoryId() : null
        );

        analysisWorkerService.process(job);
    }
}