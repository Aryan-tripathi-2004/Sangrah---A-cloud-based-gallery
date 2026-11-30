package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IAsyncStoragePurgeWorker;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.storage.StorageProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

/**
 * Asynchronous worker implementation for purging physical files from storage.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AsyncStoragePurgeWorkerImpl implements IAsyncStoragePurgeWorker {

    private final StorageProvider storageProvider;
    private final MongoTemplate mongoTemplate;

    @Override
    @Async("mediaTaskExecutor")
    public void purgeStorageKeysAsync(List<String> storageKeys) {
        if (storageKeys == null || storageKeys.isEmpty()) {
            return;
        }
        int successCount = 0;
        int failureCount = 0;
        for (String storageKey : storageKeys) {
            if (storageKey == null || storageKey.isBlank()) {
                continue;
            }
            try {
                storageProvider.delete(storageKey);
                successCount++;
            } catch (Exception e) {
                failureCount++;
                log.error("[Async Purge Worker] Failed to purge storageKey {}: {}", storageKey, e.getMessage(), e);
            }
        }
        log.info("[Async Purge Worker] Completed batch purge. Success: {}, Failures: {}", successCount, failureCount);
    }

    @Override
    @Async("mediaTaskExecutor")
    public void purgeStorageKeyAsync(String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            storageProvider.delete(storageKey);
        } catch (IOException e) {
            log.error("[Async Purge Worker] Failed to purge storageKey {}: {}", storageKey, e.getMessage(), e);
        } catch (Exception e) {
            log.error("[Async Purge Worker] Unexpected error purging storageKey {}: {}", storageKey, e.getMessage(), e);
        }
    }

    @Override
    @Async("mediaTaskExecutor")
    public void purgeStorageKeyAndClearReferenceAsync(String mediaId, String storageKey) {
        if (storageKey == null || storageKey.isBlank()) {
            return;
        }
        try {
            storageProvider.delete(storageKey);
            if (mediaId != null && !mediaId.isBlank()) {
                mongoTemplate.updateFirst(
                        Query.query(Criteria.where("_id").is(mediaId)),
                        new Update().set("storageKey", null).set("updatedAt", Instant.now()),
                        MediaDocument.class);
            }
            log.info("[Async Purge Worker] Physical file purged and storageKey cleared for media {}", mediaId);
        } catch (Exception e) {
            log.error("[Async Purge Worker] Purge failed for media {} key={} (GC will retry): {}",
                    mediaId, storageKey, e.getMessage(), e);
        }
    }
}
