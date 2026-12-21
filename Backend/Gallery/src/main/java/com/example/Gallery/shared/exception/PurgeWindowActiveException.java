package com.example.Gallery.shared.exception;

import lombok.Getter;

import java.time.Instant;

@Getter
public class PurgeWindowActiveException extends RuntimeException {
    private final String code = "NIGHTLY_PURGE_WINDOW_ACTIVE";
    private final Instant resumesAt;

    public PurgeWindowActiveException(String message, Instant resumesAt) {
        super(message);
        this.resumesAt = resumesAt;
    }
}
