package com.example.Media.application.service.helper;

import com.example.Media.infrastructure.persistence.document.OrphanedStorageKeyDocument;
import com.example.Media.infrastructure.persistence.repository.OrphanedStorageKeyRepository;
import com.example.Media.infrastructure.storage.StorageProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * Attempts immediate physical cleanup of unreferenced binaries after persistence failures,
 * recording durable retry entries when deletion itself fails so no orphan binary is stranded.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrphanedStorageCleanupRecorder {

    private static final Duration INITIAL_RETRY_DELAY = Duration.ofMinutes(5);

    private final StorageProvider storageProvider;
    private final OrphanedStorageKeyRepository orphanedStorageKeyRepository;

    public void deleteOrRecordOrphan(String storageKey, String userId, String reason) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            storageProvider.delete(storageKey);
        } catch (Exception cleanupEx) {
            log.error("[Orphan Cleanup] Failed deleting orphaned storage key {} (reason={}), recording for reconciliation: {}",
                    storageKey, reason, cleanupEx.getMessage());
            recordPendingOrphan(storageKey, userId, reason, cleanupEx.getMessage());
        }
    }

    private void recordPendingOrphan(String storageKey, String userId, String reason, String errorMessage) {
        Instant now = Instant.now();
        try {
            OrphanedStorageKeyDocument doc = orphanedStorageKeyRepository.findByStorageKey(storageKey)
                    .orElseGet(() -> OrphanedStorageKeyDocument.builder()
                            .storageKey(storageKey)
                            .userId(userId)
                            .reason(reason)
                            .createdAt(now)
                            .build());
            doc.setStatus(OrphanedStorageKeyDocument.STATUS_PENDING);
            doc.setLastError(errorMessage);
            doc.setNextRetryAt(now.plus(INITIAL_RETRY_DELAY));
            doc.setUpdatedAt(now);
            orphanedStorageKeyRepository.save(doc);
        } catch (DuplicateKeyException ignored) {
            // Concurrent cleanup recorder already persisted this storageKey as pending
        } catch (Exception persistEx) {
            log.error("[Orphan Cleanup] CRITICAL: Failed persisting orphan log for key {}: {}",
                    storageKey, persistEx.getMessage());
        }
    }
}
