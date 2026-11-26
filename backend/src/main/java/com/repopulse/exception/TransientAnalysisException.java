package com.repopulse.exception;

/**
 * Exception indicating a transient failure during analysis processing that may succeed on retry.
 */
public class TransientAnalysisException extends RuntimeException {

    public TransientAnalysisException(String message, Throwable cause) {
        super(message, cause);
    }
}
