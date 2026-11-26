package com.repopulse.exception;

/**
 * Exception indicating a requested domain resource could not be found.
 */
public class ResourceNotFoundException extends RuntimeException {

    public ResourceNotFoundException(String message) {
        super(message);
    }
}
