package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.dto.BulkPermanentDeleteResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Encapsulates batched remote permanent-delete calls to Media service during account purge,
 * keeping HTTP orchestration separated from Event database cleanup.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventAccountMediaPurger {

    public record BulkPurgeResult(Set<String> clearedIds, Set<String> failedIds, Exception lastFailure) {}

    private static final int MAX_CHUNK_SIZE = 100;

    private final MediaServiceClient mediaServiceClient;

    public BulkPurgeResult permanentlyDeleteBatch(List<String> mediaIds, String userId) {
        Set<String> cleared = new HashSet<>();
        Set<String> failed = new HashSet<>();
        Exception lastFailure = null;

        if (mediaIds == null || mediaIds.isEmpty()) {
            return new BulkPurgeResult(cleared, failed, null);
        }

        for (int start = 0; start < mediaIds.size(); start += MAX_CHUNK_SIZE) {
            int end = Math.min(mediaIds.size(), start + MAX_CHUNK_SIZE);
            List<String> chunk = mediaIds.subList(start, end);
            try {
                BulkPermanentDeleteResponse response = mediaServiceClient.permanentlyDeleteMediaBulk(chunk, userId);
                if (response == null) {
                    cleared.addAll(chunk);
                    continue;
                }
                if (response.deletedIds() != null) {
                    cleared.addAll(response.deletedIds());
                }
                if (response.failedIds() != null) {
                    failed.addAll(response.failedIds());
                }
                for (String id : chunk) {
                    if (!cleared.contains(id) && !failed.contains(id)) {
                        failed.add(id);
                    }
                }
            } catch (Exception ex) {
                lastFailure = ex;
                failed.addAll(chunk);
                log.error("[Account Purge] Bulk permanent delete failed for {} media item(s) of user {}: {}",
                        chunk.size(), userId, ex.getMessage());
            }
        }

        return new BulkPurgeResult(cleared, failed, lastFailure);
    }
}
