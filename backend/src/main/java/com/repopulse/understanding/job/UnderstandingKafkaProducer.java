package com.repopulse.understanding.job;

import com.repopulse.config.KafkaConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class UnderstandingKafkaProducer {

    private static final Logger logger = LoggerFactory.getLogger(UnderstandingKafkaProducer.class);

    private final KafkaTemplate<String, UnderstandingJobMessage> kafkaTemplate;
    private final String topic;

    public UnderstandingKafkaProducer(
            @Qualifier("understandingKafkaTemplate") KafkaTemplate<String, UnderstandingJobMessage> kafkaTemplate,
            @Value("${repopulse.kafka.understanding-topic:" + KafkaConfig.UNDERSTANDING_TOPIC + "}") String topic) {
        this.kafkaTemplate = kafkaTemplate;
        this.topic = topic;
    }

    public void sendUnderstandingJob(UnderstandingJobMessage message) {
        try {
            kafkaTemplate.send(topic, String.valueOf(message.analysisId()), message)
                    .get(15, TimeUnit.SECONDS);
            logger.info("Published understanding job to Kafka: analysisId={}, jobId={}",
                    message.analysisId(), message.jobId());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing understanding job", ex);
        } catch (ExecutionException | TimeoutException ex) {
            throw new IllegalStateException("Failed to publish understanding job to Kafka", ex);
        }
    }
}
