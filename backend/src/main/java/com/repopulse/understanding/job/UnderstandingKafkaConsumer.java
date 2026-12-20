package com.repopulse.understanding.job;

import com.repopulse.config.KafkaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

@Service
public class UnderstandingKafkaConsumer {

    private static final Logger logger = LoggerFactory.getLogger(UnderstandingKafkaConsumer.class);

    private final UnderstandingJobService understandingJobService;

    public UnderstandingKafkaConsumer(UnderstandingJobService understandingJobService) {
        this.understandingJobService = understandingJobService;
    }

    @KafkaListener(
            topics = "${repopulse.kafka.understanding-topic:" + KafkaConfig.UNDERSTANDING_TOPIC + "}",
            groupId = "${spring.kafka.consumer.group-id:repopulse-analysis-workers}",
            containerFactory = "understandingKafkaListenerContainerFactory"
    )
    public void consume(UnderstandingJobMessage message) {
        logger.info("Received understanding job from Kafka: analysisId={}, jobId={}",
                message != null ? message.analysisId() : null,
                message != null ? message.jobId() : null);
        understandingJobService.processJob(message);
    }
}
