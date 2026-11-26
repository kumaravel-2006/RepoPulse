package com.repopulse.kafka;

import com.repopulse.config.KafkaConfig;
import com.repopulse.dto.PullRequestAnalysisJob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Service;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

@Service
public class PullRequestKafkaProducer {

    private static final Logger logger =
            LoggerFactory.getLogger(PullRequestKafkaProducer.class);

    private static final long SEND_TIMEOUT_SECONDS = 10L;

    private final KafkaTemplate<String, PullRequestAnalysisJob> kafkaTemplate;
    private final String prAnalysisTopic;

    public PullRequestKafkaProducer(
            @Qualifier("prAnalysisKafkaTemplate")
            KafkaTemplate<String, PullRequestAnalysisJob> kafkaTemplate,
            @Value("${repopulse.kafka.pr-analysis-topic:" + KafkaConfig.PR_ANALYSIS_TOPIC + "}")
            String prAnalysisTopic) {

        this.kafkaTemplate = kafkaTemplate;
        this.prAnalysisTopic = prAnalysisTopic;
    }

    public void sendPullRequestAnalysisJob(PullRequestAnalysisJob job) {
        if (job == null || job.prAnalysisId() == null || job.repositoryId() == null) {
            throw new IllegalArgumentException(
                    "PullRequestAnalysisJob, prAnalysisId, and repositoryId must not be null"
            );
        }

        String key = job.prAnalysisId().toString();
        try {
            SendResult<String, PullRequestAnalysisJob> result = kafkaTemplate
                    .send(prAnalysisTopic, key, job)
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);

            if (result != null && result.getRecordMetadata() != null) {
                logger.info(
                        "Published PR analysis job: prAnalysisId={}, repoId={}, prNumber={}, partition={}, offset={}",
                        job.prAnalysisId(),
                        job.repositoryId(),
                        job.prNumber(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset()
                );
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new KafkaException("Interrupted while publishing PR analysis job id=" + job.prAnalysisId(), e);
        } catch (ExecutionException | TimeoutException e) {
            throw new KafkaException("Failed to publish PR analysis job id=" + job.prAnalysisId(), e);
        }
    }
}
