package com.example.Billing.shared.util;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * Shared utility for awaiting {@link CompletableFuture} results while preserving original
 * domain/upstream {@link RuntimeException} types without wrapping them in {@link CompletionException}.
 */
public final class AsyncCompletionUtils {

    private AsyncCompletionUtils() {
    }

    public static <T> T joinUnchecked(CompletableFuture<T> future) {
        try {
            return future.join();
        } catch (CompletionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Unexpected exception in asynchronous execution", cause);
        }
    }
}
