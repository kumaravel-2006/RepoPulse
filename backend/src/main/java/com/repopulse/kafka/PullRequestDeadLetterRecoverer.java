package com.repopulse.kafka;

import com.repopulse.dto.PullRequestAnalysisJob;
import com.repopulse.service.PullRequestPersistenceService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;

/**
 * Dead-letter recoverer for Pull Request analysis jobs that marks non-terminal records FAILED
 * before forwarding to the PR Dead Letter Topic.
 */
public class PullRequestDeadLetterRecoverer implements ConsumerAwareRecordRecoverer {

    private static final Logger logger =
            LoggerFactory.getLogger(PullRequestDeadLetterRecoverer.class);

    private final DeadLetterPublishingRecoverer deadLetterPublishingRecoverer;
    private final PullRequestPersistenceService persistenceService;

    public PullRequestDeadLetterRecoverer(
            DeadLetterPublishingRecoverer deadLetterPublishingRecoverer,
            PullRequestPersistenceService persistenceService) {

        this.deadLetterPublishingRecoverer = deadLetterPublishingRecoverer;
        this.persistenceService = persistenceService;
    }

    @Override
    public void accept(
            ConsumerRecord<?, ?> record,
            Consumer<?, ?> consumer,
            Exception exception) {

        Long prAnalysisId = extractPrAnalysisId(record);
        String errorMessage = extractErrorMessage(exception);

        logger.error(
                "Moving failed PR analysis record to DLT: topic={}, partition={}, offset={}, prAnalysisId={}, reason={}",
                record.topic(),
                record.partition(),
                record.offset(),
                prAnalysisId,
                errorMessage,
                exception
        );

        if (prAnalysisId != null) {
            try {
                persistenceService.markFailedIfNotTerminal(prAnalysisId, errorMessage);
            } catch (Exception persistenceException) {
                logger.error(
                        "Failed to mark prAnalysisId={} as FAILED during DLT recovery; still publishing to DLT",
                        prAnalysisId,
                        persistenceException
                );
            }
        }

        deadLetterPublishingRecoverer.accept(record, consumer, exception);
    }

    private Long extractPrAnalysisId(ConsumerRecord<?, ?> record) {
        if (record == null) {
            return null;
        }
        if (record.value() instanceof PullRequestAnalysisJob job && job.prAnalysisId() != null) {
            return job.prAnalysisId();
        }
        if (record.key() != null) {
            try {
                return Long.parseLong(record.key().toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private String extractErrorMessage(Exception exception) {
        if (exception == null) {
            return "PR analysis failed after exhausting retries";
        }
        Throwable root = exception;
        while (root.getCause() != null && root.getCause() != root) {
            root = root.getCause();
        }
        String message = root.getMessage();
        if (message == null || message.isBlank()) {
            return root.getClass().getSimpleName();
        }
        return root.getClass().getSimpleName() + ": " + message;
    }
}
