package com.example.Billing.shared.exception;

/**
 * Raised when a required downstream microservice is unavailable or fails unexpectedly.
 */
public class UpstreamServiceException extends RuntimeException {

    public UpstreamServiceException(String message) {
        super(message);
    }

    public UpstreamServiceException(String message, Throwable cause) {
        super(message, cause);
    }
}
