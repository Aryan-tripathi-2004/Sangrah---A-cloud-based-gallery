package com.example.Event.application.service.impl;

import com.example.Event.application.service.helper.EventMediaSupport;
import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Periodically backfills missing metadata on legacy event media approvals in bounded batches,
 * keeping HTTP GET read paths completely free of remote Feign calls and database writes.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "event.media.metadata-backfill.enabled", havingValue = "true", matchIfMissing = true)
public class LegacyApprovalMetadataBackfillScheduler {

    private final MongoTemplate mongoTemplate;
    private final EventMediaApprovalRepository approvalRepository;
    private final MediaServiceClient mediaServiceClient;
    private final EventMediaSupport mediaSupport;

    @Value("${event.media.metadata-backfill.batch-size:50}")
    private int batchSize = 50;

    @Scheduled(fixedDelayString = "${event.media.metadata-backfill.delay-ms:300000}")
    public void scheduledBackfill() {
        backfillBatch();
    }

    public int backfillBatch() {
        int safeLimit = Math.max(1, Math.min(200, batchSize));
        Criteria missingMetadata = new Criteria().andOperator(
                Criteria.where("deletedAt").is(null),
                new Criteria().orOperator(
                        Criteria.where("fileName").is(null),
                        Criteria.where("mimeType").is(null),
                        Criteria.where("sizeBytes").is(null),
                        Criteria.where("sizeBytes").lte(0)));
        Query query = Query.query(missingMetadata)
                .with(Sort.by(Sort.Order.asc("_id")))
                .limit(safeLimit);

        List<EventMediaApprovalDocument> incomplete = mongoTemplate.find(query, EventMediaApprovalDocument.class);
        if (incomplete.isEmpty()) {
            return 0;
        }

        List<EventMediaApprovalDocument> updated = new ArrayList<>();
        for (EventMediaApprovalDocument approval : incomplete) {
            if (approval.getMediaId() == null || approval.getMediaId().isBlank()) {
                continue;
            }
            try {
                MediaServiceResponse details = mediaServiceClient.getMediaDetails(approval.getMediaId());
                if (details == null) {
                    continue;
                }
                boolean changed = false;
                if ((approval.getFileName() == null || approval.getFileName().isBlank()) && details.resolvedTitle() != null) {
                    approval.setFileName(details.resolvedTitle());
                    changed = true;
                }
                if ((approval.getMimeType() == null || approval.getMimeType().isBlank()) && details.mimeType() != null) {
                    approval.setMimeType(details.mimeType());
                    changed = true;
                }
                if ((approval.getSizeBytes() == null || approval.getSizeBytes() <= 0)
                        && details.sizeBytes() != null && details.sizeBytes() > 0) {
                    approval.setSizeBytes(details.sizeBytes());
                    changed = true;
                }
                String correctType = mediaSupport.detectIsVideo(
                        details.mediaType(), approval.getMimeType(), approval.getFileName()) ? "VIDEO" : "IMAGE";
                if (!correctType.equals(approval.getMediaType())) {
                    approval.setMediaType(correctType);
                    changed = true;
                }
                if (changed) {
                    updated.add(approval);
                }
            } catch (Exception ex) {
                log.debug("[Metadata Backfill] Skipped approval {} (media {}): {}",
                        approval.getId(), approval.getMediaId(), ex.getMessage());
            }
        }

        if (!updated.isEmpty()) {
            approvalRepository.saveAll(updated);
            log.info("[Metadata Backfill] Updated {} legacy event media approval record(s)", updated.size());
        }
        return updated.size();
    }
}
