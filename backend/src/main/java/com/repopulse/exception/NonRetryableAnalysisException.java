package com.repopulse.exception;

/**
 * Exception indicating a permanent analysis job failure that must not be retried
 * and should be routed directly to dead-letter recovery.
 */
public class NonRetryableAnalysisException extends RuntimeException {

    public NonRetryableAnalysisException(String message) {
        super(message);
    }

    public NonRetryableAnalysisException(String message, Throwable cause) {
        super(message, cause);
    }
}
