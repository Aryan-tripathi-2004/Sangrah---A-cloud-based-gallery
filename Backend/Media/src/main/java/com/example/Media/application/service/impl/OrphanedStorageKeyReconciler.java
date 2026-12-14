package com.example.Media.application.service.impl;

import com.example.Media.infrastructure.persistence.document.OrphanedStorageKeyDocument;
import com.example.Media.infrastructure.persistence.repository.OrphanedStorageKeyRepository;
import com.example.Media.infrastructure.storage.StorageProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Periodically reconciles {@link OrphanedStorageKeyDocument} records created when
 * metadata persistence failed and immediate physical cleanup also threw an error.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "media.gc.enabled", havingValue = "true", matchIfMissing = true)
public class OrphanedStorageKeyReconciler {

    private static final int MAX_BACKOFF_MINUTES = 60;

    private final OrphanedStorageKeyRepository orphanedStorageKeyRepository;
    private final StorageProvider storageProvider;

    @Value("${media.orphan.batch-size:100}")
    private int batchSize;

    @Scheduled(fixedDelayString = "${media.orphan.reconcile-delay-ms:300000}")
    public void scheduledReconcile() {
        reconcilePendingKeys();
    }

    public int reconcilePendingKeys() {
        int safeBatch = Math.max(1, Math.min(500, batchSize));
        Instant now = Instant.now();
        Pageable pageable = PageRequest.of(0, safeBatch, Sort.by(
                Sort.Order.asc("nextRetryAt"),
                Sort.Order.asc("_id")));

        Page<OrphanedStorageKeyDocument> batchPage = orphanedStorageKeyRepository
                .findByStatusAndNextRetryAtLessThanEqual(OrphanedStorageKeyDocument.STATUS_PENDING, now, pageable);
        List<OrphanedStorageKeyDocument> batch = batchPage.getContent();
        if (batch.isEmpty()) {
            return 0;
        }

        int resolved = 0;
        for (OrphanedStorageKeyDocument doc : batch) {
            String key = doc.getStorageKey();
            try {
                if (key != null && !key.isBlank() && storageProvider.exists(key)) {
                    storageProvider.delete(key);
                }
                orphanedStorageKeyRepository.delete(doc);
                resolved++;
            } catch (Exception ex) {
                int attempts = doc.getAttemptCount() + 1;
                long delayMinutes = Math.min(MAX_BACKOFF_MINUTES, 5L * (1L << Math.min(attempts, 4)));
                doc.setAttemptCount(attempts);
                doc.setLastError(ex.getMessage());
                doc.setNextRetryAt(now.plus(Duration.ofMinutes(delayMinutes)));
                doc.setUpdatedAt(now);
                orphanedStorageKeyRepository.save(doc);
                log.warn("[Orphan Reconciler] Failed retry #{} for key {}: {}", attempts, key, ex.getMessage());
            }
        }

        if (resolved > 0) {
            log.info("[Orphan Reconciler] Resolved {}/{} orphaned storage key(s)", resolved, batch.size());
        }
        return resolved;
    }
}
