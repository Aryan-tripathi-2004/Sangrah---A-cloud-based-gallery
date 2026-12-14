package com.example.Media.application.service.impl;

import com.example.Media.application.service.interfaces.IMediaStorageGarbageCollectionService;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.infrastructure.persistence.repository.StorageUsageLedgerRepository;
import com.example.Media.infrastructure.storage.StorageProvider;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;

/**
 * Nightly garbage collector (11:55 PM) sweeping ALL soft-deleted media past the configured
 * retention threshold plus any orphaned binaries where async purge failed.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(name = "media.gc.enabled", havingValue = "true", matchIfMissing = true)
public class MediaStorageGarbageCollectionServiceImpl implements IMediaStorageGarbageCollectionService {

    private final MediaRepository mediaRepository;
    private final StorageUsageLedgerRepository ledgerRepository;
    private final StorageProvider storageProvider;
    private final MongoTemplate mongoTemplate;

    @Value("${media.gc.batch-size:500}")
    private int batchSize;

    @Value("${media.gc.retention-days:0}")
    private int retentionDays;

    @Value("${media.gc.zone:Asia/Kolkata}")
    private String gcZone;

    @Override
    @Scheduled(cron = "${media.gc.cron:0 55 23 * * *}", zone = "${media.gc.zone:Asia/Kolkata}")
    public void purgeOrphanedStorageFiles() {
        sweepOrphanedStorageFiles();
    }

    @Override
    public int sweepOrphanedStorageFiles() {
        int safeBatchSize = Math.max(1, batchSize);
        Instant now = Instant.now();
        ZoneId zoneId = ZoneId.of(gcZone);
        Instant cutoff = retentionDays > 0
                ? ZonedDateTime.now(zoneId).minusDays(retentionDays).toInstant()
                : now;

        log.info("[Media GC] Starting full keyset physical purge sweep (batchSize={}, retentionDays={}, cutoff={})",
                safeBatchSize, retentionDays, cutoff);

        int purgedCount = 0;
        int alreadyPurgedCount = 0;
        int failedCount = 0;
        String lastSeenId = null;

        while (true) {
            Criteria eligibilityCriteria = new Criteria().andOperator(
                    Criteria.where("storageKey").ne(null),
                    new Criteria().orOperator(
                            Criteria.where("permanentlyDeletedAt").ne(null),
                            Criteria.where("deletedAt").lte(cutoff)
                    )
            );
            Criteria cursorCriteria = lastSeenId != null
                    ? new Criteria().andOperator(eligibilityCriteria, Criteria.where("_id").gt(lastSeenId))
                    : eligibilityCriteria;

            Query query = Query.query(cursorCriteria)
                    .with(Sort.by(Sort.Direction.ASC, "_id"))
                    .limit(safeBatchSize);

            List<MediaDocument> batch = mongoTemplate.find(query, MediaDocument.class);
            if (batch.isEmpty()) {
                break;
            }

            for (MediaDocument doc : batch) {
                lastSeenId = doc.getId();
                String storageKey = doc.getStorageKey();
                if (storageKey == null || storageKey.isBlank()) {
                    markPurgedAndClearKey(doc, now);
                    continue;
                }

                try {
                    if (storageProvider.exists(storageKey)) {
                        storageProvider.delete(storageKey);
                        purgedCount++;
                    } else {
                        alreadyPurgedCount++;
                    }
                    // Clear storageKey ONLY after physical storage confirms deletion or absence
                    markPurgedAndClearKey(doc, now);
                } catch (Exception e) {
                    failedCount++;
                    log.error("[Media GC] Failed purging key {} for media {}: {}", storageKey, doc.getId(), e.getMessage());
                }
            }
        }

        log.info("[Media GC] Sweep finished. Purged={}, AlreadyAbsent={}, Failed={}",
                purgedCount, alreadyPurgedCount, failedCount);
        return purgedCount;
    }

    private void markPurgedAndClearKey(MediaDocument doc, Instant now) {
        if (doc.getDeletedAt() == null) {
            doc.setDeletedAt(now);
        }
        if (doc.getPermanentlyDeletedAt() == null) {
            doc.setPermanentlyDeletedAt(now);
        }
        doc.setStorageKey(null);
        doc.setUpdatedAt(now);
        mediaRepository.save(doc);

        List<StorageUsageLedgerDocument> ledgerEntries = ledgerRepository.findByDomainRefId(doc.getId());
        if (!ledgerEntries.isEmpty()) {
            for (StorageUsageLedgerDocument ledger : ledgerEntries) {
                if (ledger.isActive()) {
                    ledger.setEndAt(now);
                }
                if (ledger.getPermanentlyDeletedAt() == null) {
                    ledger.setPermanentlyDeletedAt(now);
                }
            }
            ledgerRepository.saveAll(ledgerEntries);
        }
    }
}
