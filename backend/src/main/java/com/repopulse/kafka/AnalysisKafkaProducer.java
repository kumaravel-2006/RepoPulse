package com.repopulse.kafka;

import com.repopulse.config.KafkaConfig;
import com.repopulse.dto.AnalysisJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class AnalysisKafkaProducer {

    private static final Logger logger =
            LoggerFactory.getLogger(AnalysisKafkaProducer.class);

    private static final long SEND_TIMEOUT_SECONDS = 10L;

    private final KafkaTemplate<String, AnalysisJob> kafkaTemplate;
    private final String analysisTopic;

    public AnalysisKafkaProducer(
            KafkaTemplate<String, AnalysisJob> kafkaTemplate,
            @Value("${repopulse.kafka.analysis-topic:" + KafkaConfig.ANALYSIS_TOPIC + "}")
            String analysisTopic) {

        this.kafkaTemplate = kafkaTemplate;
        this.analysisTopic = analysisTopic;
    }

    public void sendAnalysisJob(AnalysisJob job) {
        if (job == null || job.analysisId() == null || job.repositoryId() == null) {
            throw new IllegalArgumentException("AnalysisJob, analysisId, and repositoryId must not be null");
        }

        String key = job.analysisId().toString();
        try {
            SendResult<String, AnalysisJob> result = kafkaTemplate
                    .send(analysisTopic, key, job)
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (result != null && result.getRecordMetadata() != null) {
                logger.info(
                        "Published analysis job: analysisId={}, repositoryId={}, topic={}, partition={}, offset={}",
                        job.analysisId(),
                        job.repositoryId(),
                        result.getRecordMetadata().topic(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset()
                );
            } else {
                logger.info(
                        "Published analysis job: analysisId={}, repositoryId={}, topic={}",
                        job.analysisId(),
                        job.repositoryId(),
                        analysisTopic
                );
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Interrupted while publishing analysis job id=" + job.analysisId(), e);
        } catch (ExecutionException | TimeoutException e) {
            throw new KafkaException("Failed to publish analysis job id=" + job.analysisId(), e);
        }
    }
}