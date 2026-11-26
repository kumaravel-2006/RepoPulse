package com.repopulse.kafka;

import com.repopulse.dto.AnalysisJob;
import com.repopulse.service.AnalysisPersistenceService;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ConsumerAwareRecordRecoverer;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;

/**
 * Exhausted-retry and poison-pill recoverer that transitions non-terminal analyses
 * to FAILED in PostgreSQL before forwarding the record to the Dead Letter Topic.
 */
public class AnalysisDeadLetterRecoverer implements ConsumerAwareRecordRecoverer {

    private static final Logger logger =
            LoggerFactory.getLogger(AnalysisDeadLetterRecoverer.class);

    private final DeadLetterPublishingRecoverer deadLetterPublishingRecoverer;
    private final AnalysisPersistenceService analysisPersistenceService;

    public AnalysisDeadLetterRecoverer(
            DeadLetterPublishingRecoverer deadLetterPublishingRecoverer,
            AnalysisPersistenceService analysisPersistenceService) {

        this.deadLetterPublishingRecoverer = deadLetterPublishingRecoverer;
        this.analysisPersistenceService = analysisPersistenceService;
    }

    @Override
    public void accept(
            ConsumerRecord<?, ?> record,
            Consumer<?, ?> consumer,
            Exception exception) {

        Long analysisId = extractAnalysisId(record);
        String errorMessage = extractErrorMessage(exception);

        logger.error(
                "Moving failed analysis record to DLT: topic={}, partition={}, offset={}, analysisId={}, reason={}",
                record.topic(),
                record.partition(),
                record.offset(),
                analysisId,
                errorMessage,
                exception
        );

        if (analysisId != null) {
            try {
                analysisPersistenceService.markFailedIfNotTerminal(
                        analysisId,
                        errorMessage
                );
            } catch (Exception persistenceException) {
                logger.error(
                        "Failed to mark analysisId={} as FAILED during DLT recovery; still publishing to DLT",
                        analysisId,
                        persistenceException
                );
            }
        }

        deadLetterPublishingRecoverer.accept(record, consumer, exception);
    }

    private Long extractAnalysisId(ConsumerRecord<?, ?> record) {
        if (record == null) {
            return null;
        }
        if (record.value() instanceof AnalysisJob job && job.analysisId() != null) {
            return job.analysisId();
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
            return "Analysis failed after exhausting retries";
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
