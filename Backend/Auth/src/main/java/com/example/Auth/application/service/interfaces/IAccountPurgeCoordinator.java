package com.example.Auth.application.service.interfaces;

/**
 * Coordinates durable, idempotent cross-service cascade purges upon final account deletion.
 */
public interface IAccountPurgeCoordinator {

    /**
     * Records or retrieves a durable purge job for the specified user.
     */
    void enqueuePurgeJob(String userId);

    /**
     * Attempts cleanup across all required downstream services that have not yet succeeded.
     * Returns {@code true} only when every downstream service acknowledges cleanup.
     */
    boolean executePurgeJob(String userId);

    /**
     * Removes the Auth user tombstone first, then removes the COMPLETED purge job record
     * so crashes between the two steps remain recoverable.
     */
    void finalizeUserTombstone(String userId);

    /**
     * Retries due durable purge jobs and finishes any orphaned COMPLETED cleanups in bounded batches.
     */
    void retryPendingPurgeJobs();
}
