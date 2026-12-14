package com.example.Media.application.service.impl;

import com.example.Media.api.dto.response.BulkPermanentDeleteResponse;
import com.example.Media.api.dto.response.MediaDeleteResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.helper.MediaPersistenceHelper;
import com.example.Media.application.service.helper.OrphanedStorageCleanupRecorder;
import com.example.Media.application.service.interfaces.IAsyncStoragePurgeWorker;
import com.example.Media.application.service.interfaces.IMediaAuthorizationService;
import com.example.Media.application.service.interfaces.IMediaDomainClassifier;
import com.example.Media.application.service.interfaces.IMediaQuotaService;
import com.example.Media.application.service.interfaces.IMediaStorageLifecycleService;
import com.example.Media.application.service.interfaces.IMediaTelemetryService;
import com.example.Media.application.service.interfaces.IMimeTypeDetector;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.infrastructure.persistence.document.UploadSessionDocument;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.infrastructure.persistence.repository.StorageUsageLedgerRepository;
import com.example.Media.infrastructure.persistence.repository.UploadSessionRepository;
import com.example.Media.infrastructure.storage.StorageProvider;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import com.example.Media.shared.exception.DomainValidationException;
import com.example.Media.shared.exception.MediaProcessingException;
import com.example.Media.shared.exception.ResourceNotFoundException;
import com.example.Media.shared.util.PurgeWindowGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Handles media upload validation, SHA-256 deduplication, quota enforcement,
 * Recycle Bin soft-delete/restore (same-day window + quota check), and permanent purge.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaStorageLifecycleServiceImpl implements IMediaStorageLifecycleService {

    private final MediaRepository mediaRepository;
    private final StorageUsageLedgerRepository ledgerRepository;
    private final StorageProvider storageProvider;
    private final MediaMapper mediaMapper;
    private final IAsyncStoragePurgeWorker asyncStoragePurgeWorker;
    private final MediaPersistenceHelper mediaPersistenceHelper;
    private final IMediaTelemetryService telemetryService;
    private final IMimeTypeDetector mimeTypeDetector;
    private final IMediaDomainClassifier domainClassifier;
    private final IMediaAuthorizationService authorizationService;
    private final IMediaQuotaService mediaQuotaService;
    private final PurgeWindowGuard purgeWindowGuard;
    private final UploadSessionRepository uploadSessionRepository;
    private final OrphanedStorageCleanupRecorder orphanedStorageCleanupRecorder;
    private final MongoTemplate mongoTemplate;

    @Value("${media.account-purge.batch-size:100}")
    private int accountPurgeBatchSize = 100;

    @Value("${media.storage.limit.bytes:107374182400}")
    private long storageLimitBytes;

    @Value("${media.upload.max-size:10737418240}")
    private long maxFileSize;

    @Value("${sangrah.storage.provider:LOCAL}")
    private String storageProviderName;

    @Override
    public MediaResponse uploadAndPersist(
            String userId,
            MediaDomain domain,
            String entityRefId,
            MultipartFile file,
            String entityName,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole,
            List<String> customTags,
            ClassificationTag classificationTag) {
        if (file == null || file.isEmpty()) {
            throw new DomainValidationException("File cannot be empty");
        }
        if (file.getSize() > maxFileSize) {
            throw new DomainValidationException("File size exceeds limit: " + file.getSize() + " > " + maxFileSize);
        }

        MediaDomain canonicalDomain = domainClassifier.normalizeDomain(domain);
        ClassificationTag resolvedTag = domainClassifier.resolveClassificationTag(domain, classificationTag);
        String mimeType = mimeTypeDetector.detectAndValidateMimeType(file);
        enforceQuota(userId, file.getSize());

        String checksum = mimeTypeDetector.calculateSha256Checksum(file);
        Optional<MediaDocument> duplicate = mediaPersistenceHelper.findDuplicateMedia(
                userId, canonicalDomain, resolvedTag, entityRefId, checksum);
        if (duplicate.isPresent()) {
            log.info("[Media Upload] Dedup HIT: existing ID={} for domain={}, tag={}",
                    duplicate.get().getId(), canonicalDomain, resolvedTag);
            return mediaMapper.toResponse(duplicate.get());
        }

        String storageKey;
        try {
            storageKey = storageProvider.save(file);
        } catch (Exception e) {
            log.error("Storage provider failure: {}", e.getMessage());
            throw new MediaProcessingException("Failed to save binary to storage provider", e);
        }

        MediaResponse saved;
        try {
            saved = mediaPersistenceHelper.persistMediaRecords(
                    userId, canonicalDomain, entityRefId, file, checksum, mimeType, storageKey, storageProviderName,
                    entityName, uploaderUserId, uploaderName, uploaderRole, customTags, resolvedTag);
        } catch (Exception e) {
            log.error("Metadata persistence failed, cleaning up orphaned storage key {}: {}", storageKey, e.getMessage());
            orphanedStorageCleanupRecorder.deleteOrRecordOrphan(storageKey, userId, "UPLOAD_PERSIST_FAILED");
            throw e;
        }
        notifyQuotaSafely(userId);
        return saved;
    }

    @Override
    public MediaDeleteResponse softDelete(String mediaId, String callerUserId, String role, String deletedByName) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Moving media to Trash");
        MediaDocument mediaDoc = mediaRepository.findById(mediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found: " + mediaId));

        // Authorize BEFORE checking deletion status to prevent existence/status oracle leaks
        authorizationService.verifyCanModifyOrDelete(mediaDoc, callerUserId, role);

        if (mediaDoc.isDeleted()) {
            return new MediaDeleteResponse("success", "Media already deleted");
        }

        Instant now = Instant.now();
        String effectiveDeletedByName = (deletedByName != null && !deletedByName.isBlank()) ? deletedByName : callerUserId;
        mediaDoc.setDeletedAt(now);
        mediaDoc.setDeletedByUserId(callerUserId);
        mediaDoc.setDeletedByName(effectiveDeletedByName);
        mediaDoc.setUpdatedAt(now);
        mediaRepository.save(mediaDoc);

        closeLedgerEntries(List.of(mediaId), now, callerUserId, effectiveDeletedByName);
        return new MediaDeleteResponse("success", "Media moved to Recycle Bin");
    }

    @Override
    public MediaDeleteResponse softDeleteBulk(List<String> mediaIds, String callerUserId, String role) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Moving media to Trash");
        if (mediaIds == null || mediaIds.isEmpty()) {
            return new MediaDeleteResponse("success", "No media IDs provided");
        }

        List<MediaDocument> mediaDocs = mediaRepository.findAllById(mediaIds);
        for (MediaDocument doc : mediaDocs) {
            authorizationService.verifyCanModifyOrDelete(doc, callerUserId, role);
        }

        Instant now = Instant.now();
        List<MediaDocument> docsToUpdate = new ArrayList<>();
        List<String> authorizedIds = new ArrayList<>();
        for (MediaDocument doc : mediaDocs) {
            if (doc.getDeletedAt() == null) {
                doc.setDeletedAt(now);
                doc.setDeletedByUserId(callerUserId);
                doc.setUpdatedAt(now);
                docsToUpdate.add(doc);
                authorizedIds.add(doc.getId());
            }
        }

        if (!docsToUpdate.isEmpty()) {
            mediaRepository.saveAll(docsToUpdate);
            closeLedgerEntries(authorizedIds, now, callerUserId, null);
        }

        return new MediaDeleteResponse("success", docsToUpdate.size() + " items deleted");
    }

    @Override
    public MediaResponse restore(String mediaId, String callerUserId, String role) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Restoring media from Trash");
        MediaDocument mediaDoc = mediaRepository.findById(mediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found: " + mediaId));

        authorizationService.verifyCanModifyOrDelete(mediaDoc, callerUserId, role);
        authorizationService.verifySameDayRestoreWindow(mediaDoc);

        if (!mediaDoc.isDeleted()) {
            return mediaMapper.toResponse(mediaDoc);
        }

        long sizeBytes = mediaDoc.getSizeBytes() != null ? mediaDoc.getSizeBytes() : 0L;
        enforceQuota(mediaDoc.getUserId(), sizeBytes);

        mediaDoc.setDeletedAt(null);
        mediaDoc.setDeletedByUserId(null);
        mediaDoc.setDeletedByName(null);
        mediaDoc.setUpdatedAt(Instant.now());
        mediaRepository.save(mediaDoc);

        List<StorageUsageLedgerDocument> ledgerEntries = ledgerRepository.findByDomainRefId(mediaId);
        if (!ledgerEntries.isEmpty()) {
            for (StorageUsageLedgerDocument entry : ledgerEntries) {
                entry.setEndAt(null);
                entry.setDeletedByUserId(null);
                entry.setDeletedByName(null);
            }
            ledgerRepository.saveAll(ledgerEntries);
        }

        log.info("[Media Restore] Media {} restored successfully for user {}", mediaId, mediaDoc.getUserId());
        return mediaMapper.toResponse(mediaDoc);
    }

    @Override
    public MediaDeleteResponse permanentlyDelete(String mediaId, String callerUserId, String role) {
        MediaDocument mediaDoc = mediaRepository.findById(mediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found: " + mediaId));

        authorizationService.verifyCanModifyOrDelete(mediaDoc, callerUserId, role);

        boolean trustedSystem = authorizationService.isTrustedAdminOrSystem(callerUserId, role);
        if (!trustedSystem) {
            if (mediaDoc.isPermanentlyDeleted()) {
                throw new DomainValidationException("Media has already been permanently deleted");
            }
            if (mediaDoc.isDeleted()) {
                authorizationService.verifySameDayTrashWindow(mediaDoc, "permanently deleted");
            }
        } else if (mediaDoc.isPermanentlyDeleted() && mediaDoc.getStorageKey() == null) {
            return new MediaDeleteResponse("success", "Media permanently deleted");
        }

        Instant now = Instant.now();
        String keyToPurge = mediaDoc.getStorageKey();

        // Mark permanently purged in DB BEFORE async physical deletion so Recycle Bin / restore reject immediately,
        // while preserving storageKey until AsyncStoragePurgeWorker (or GC fallback) confirms disk deletion.
        if (mediaDoc.getDeletedAt() == null) {
            mediaDoc.setDeletedAt(now);
        }
        if (mediaDoc.getPermanentlyDeletedAt() == null) {
            mediaDoc.setPermanentlyDeletedAt(now);
        }
        if (mediaDoc.getDeletedByUserId() == null) {
            mediaDoc.setDeletedByUserId(callerUserId);
        }
        mediaDoc.setUpdatedAt(now);
        mediaRepository.save(mediaDoc);

        List<StorageUsageLedgerDocument> ledgerEntries = ledgerRepository.findByDomainRefId(mediaId);
        if (!ledgerEntries.isEmpty()) {
            for (StorageUsageLedgerDocument entry : ledgerEntries) {
                if (entry.isActive()) {
                    entry.setEndAt(now);
                }
                if (entry.getPermanentlyDeletedAt() == null) {
                    entry.setPermanentlyDeletedAt(now);
                }
                if (entry.getDeletedByUserId() == null) {
                    entry.setDeletedByUserId(callerUserId);
                }
            }
            ledgerRepository.saveAll(ledgerEntries);
        }

        if (keyToPurge != null && !keyToPurge.isBlank()) {
            asyncStoragePurgeWorker.purgeStorageKeyAndClearReferenceAsync(mediaDoc.getId(), keyToPurge);
        }

        return new MediaDeleteResponse("success", "Media permanently deleted");
    }

    @Override
    public BulkPermanentDeleteResponse permanentlyDeleteBulk(List<String> mediaIds, String callerUserId, String role) {
        if (mediaIds == null || mediaIds.isEmpty()) {
            return new BulkPermanentDeleteResponse(List.of(), List.of(), "success", "No media IDs provided");
        }
        Set<String> distinctIds = mediaIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .map(String::trim)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (distinctIds.isEmpty()) {
            return new BulkPermanentDeleteResponse(List.of(), List.of(), "success", "No media IDs provided");
        }

        List<MediaDocument> foundDocs = mediaRepository.findAllById(distinctIds);
        Map<String, MediaDocument> docById = foundDocs.stream()
                .collect(Collectors.toMap(MediaDocument::getId, Function.identity(), (a, b) -> a));

        boolean trustedSystem = authorizationService.isTrustedAdminOrSystem(callerUserId, role);
        Instant now = Instant.now();

        List<String> deletedIds = new ArrayList<>();
        List<String> failedIds = new ArrayList<>();
        List<MediaDocument> docsToSave = new ArrayList<>();
        List<String> ledgerTargetIds = new ArrayList<>();
        List<MediaDocument> asyncPurgeTargets = new ArrayList<>();

        for (String mediaId : distinctIds) {
            MediaDocument doc = docById.get(mediaId);
            if (doc == null) {
                // Already purged/absent — treat idempotently as cleared for internal cleanup callers
                deletedIds.add(mediaId);
                continue;
            }
            try {
                authorizationService.verifyCanModifyOrDelete(doc, callerUserId, role);
                if (!trustedSystem) {
                    if (doc.isPermanentlyDeleted()) {
                        throw new DomainValidationException("Media has already been permanently deleted");
                    }
                    if (doc.isDeleted()) {
                        authorizationService.verifySameDayTrashWindow(doc, "permanently deleted");
                    }
                } else if (doc.isPermanentlyDeleted() && doc.getStorageKey() == null) {
                    deletedIds.add(mediaId);
                    continue;
                }

                if (doc.getDeletedAt() == null) {
                    doc.setDeletedAt(now);
                }
                if (doc.getPermanentlyDeletedAt() == null) {
                    doc.setPermanentlyDeletedAt(now);
                }
                if (doc.getDeletedByUserId() == null) {
                    doc.setDeletedByUserId(callerUserId);
                }
                doc.setUpdatedAt(now);
                docsToSave.add(doc);
                ledgerTargetIds.add(mediaId);
                if (doc.getStorageKey() != null && !doc.getStorageKey().isBlank()) {
                    asyncPurgeTargets.add(doc);
                }
                deletedIds.add(mediaId);
            } catch (Exception ex) {
                log.warn("[Bulk Permanent Delete] Failed marking media {} for deletion: {}", mediaId, ex.getMessage());
                failedIds.add(mediaId);
            }
        }

        if (!docsToSave.isEmpty()) {
            mediaRepository.saveAll(docsToSave);
        }

        if (!ledgerTargetIds.isEmpty()) {
            List<StorageUsageLedgerDocument> ledgerEntries = ledgerRepository.findByDomainRefIdIn(ledgerTargetIds);
            if (!ledgerEntries.isEmpty()) {
                for (StorageUsageLedgerDocument entry : ledgerEntries) {
                    if (entry.isActive()) {
                        entry.setEndAt(now);
                    }
                    if (entry.getPermanentlyDeletedAt() == null) {
                        entry.setPermanentlyDeletedAt(now);
                    }
                    if (entry.getDeletedByUserId() == null) {
                        entry.setDeletedByUserId(callerUserId);
                    }
                }
                ledgerRepository.saveAll(ledgerEntries);
            }
        }

        for (MediaDocument target : asyncPurgeTargets) {
            asyncStoragePurgeWorker.purgeStorageKeyAndClearReferenceAsync(target.getId(), target.getStorageKey());
        }

        String status = failedIds.isEmpty() ? "success" : "partial";
        String message = deletedIds.size() + " item(s) permanently deleted"
                + (failedIds.isEmpty() ? "" : ", " + failedIds.size() + " failed");
        return new BulkPermanentDeleteResponse(deletedIds, failedIds, status, message);
    }

    @Override
    public void reclassify(
            String mediaId,
            MediaDomain domain,
            String entityRefId,
            String entityName,
            ClassificationTag classificationTag,
            String ownerUserId) {
        mediaRepository.findById(mediaId).ifPresent(doc -> {
            if (domain != null) doc.setDomain(domainClassifier.normalizeDomain(domain));
            if (entityRefId != null) doc.setEntityRefId(entityRefId);
            if (entityName != null) doc.setEntityName(entityName);
            if (classificationTag != null) doc.setClassificationTag(classificationTag);
            if (ownerUserId != null && !ownerUserId.isBlank()) doc.setUserId(ownerUserId);
            mediaRepository.save(doc);
        });

        ledgerRepository.findFirstByDomainRefId(mediaId).ifPresent(ledger -> {
            if (domain != null) ledger.setDomain(domainClassifier.normalizeDomain(domain));
            if (entityRefId != null) ledger.setEntityRefId(entityRefId);
            if (entityName != null) ledger.setEntityName(entityName);
            if (classificationTag != null) ledger.setClassificationTag(classificationTag);
            if (ownerUserId != null && !ownerUserId.isBlank()) ledger.setUserId(ownerUserId);
            ledgerRepository.save(ledger);
        });
    }

    private void enforceQuota(String userId, long additionalBytes) {
        mediaQuotaService.enforceUploadQuota(userId, additionalBytes);
    }

    private void closeLedgerEntries(List<String> mediaIds, Instant endAt, String deletedByUserId, String deletedByName) {
        List<StorageUsageLedgerDocument> ledgerEntries = ledgerRepository.findByDomainRefIdIn(mediaIds);
        List<StorageUsageLedgerDocument> entriesToUpdate = new ArrayList<>();
        for (StorageUsageLedgerDocument entry : ledgerEntries) {
            if (entry.isActive()) {
                entry.setEndAt(endAt);
                entry.setDeletedByUserId(deletedByUserId);
                if (deletedByName != null) {
                    entry.setDeletedByName(deletedByName);
                }
                entriesToUpdate.add(entry);
            }
        }
        if (!entriesToUpdate.isEmpty()) {
            ledgerRepository.saveAll(entriesToUpdate);
        }
    }

    @Override
    public MediaResponse cloneMedia(
            String sourceMediaId,
            String targetUserId,
            MediaDomain targetDomain,
            String targetEntityRefId,
            String targetEntityName,
            ClassificationTag requestedTag,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole) {
        MediaDocument source = mediaRepository.findById(sourceMediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found: " + sourceMediaId));
        if (source.isDeleted() || source.isPermanentlyDeleted() || source.getStorageKey() == null) {
            throw new DomainValidationException("Cannot clone deleted or permanently purged media");
        }

        MediaDomain canonicalDomain = domainClassifier.normalizeDomain(targetDomain);
        ClassificationTag resolvedTag = domainClassifier.resolveClassificationTag(targetDomain, requestedTag);
        long sizeBytes = source.getSizeBytes() != null ? source.getSizeBytes() : 0L;

        enforceQuota(targetUserId, sizeBytes);

        Optional<MediaDocument> duplicate = mediaPersistenceHelper.findDuplicateMedia(
                targetUserId, canonicalDomain, resolvedTag, targetEntityRefId, source.getChecksumSha256());
        if (duplicate.isPresent()) {
            return mediaMapper.toResponse(duplicate.get());
        }

        String clonedKey;
        try {
            clonedKey = storageProvider.copyExisting(source.getStorageKey(), source.getOriginalFileName());
        } catch (Exception ex) {
            throw new MediaProcessingException("Failed cloning binary file: " + ex.getMessage(), ex);
        }

        MediaResponse saved;
        try {
            saved = mediaPersistenceHelper.persistMediaRecordsFromMetadata(
                    targetUserId,
                    canonicalDomain,
                    targetEntityRefId,
                    source.getOriginalFileName(),
                    sizeBytes,
                    source.getChecksumSha256(),
                    source.getMimeType(),
                    clonedKey,
                    storageProviderName,
                    targetEntityName,
                    uploaderUserId,
                    uploaderName,
                    uploaderRole,
                    source.getCustomTags(),
                    resolvedTag,
                    null);
        } catch (Exception ex) {
            orphanedStorageCleanupRecorder.deleteOrRecordOrphan(clonedKey, targetUserId, "CLONE_PERSIST_FAILED");
            throw ex;
        }
        notifyQuotaSafely(targetUserId);
        return saved;
    }

    private void notifyQuotaSafely(String userId) {
        try {
            long updatedUsed = telemetryService.getStorageUsageBytes(userId);
            mediaQuotaService.notifyThresholdAfterUpload(userId, updatedUsed);
        } catch (Exception notifyEx) {
            log.warn("Post-persistence quota notification failed for user {} (saved media untouched): {}",
                    userId, notifyEx.getMessage());
        }
    }

    @Override
    public long purgeAllUserMedia(String userId) {
        int safeBatchSize = Math.max(1, accountPurgeBatchSize);
        long totalPurgedDocs = 0L;
        int totalFailedDocs = 0;
        int totalFailedSessions = 0;
        Instant now = Instant.now();
        Exception lastFailure = null;

        String lastMediaId = null;
        while (true) {
            List<MediaDocument> batch = fetchNextMediaBatch(userId, lastMediaId, safeBatchSize);
            if (batch.isEmpty()) {
                break;
            }
            List<MediaDocument> purgedDocs = new ArrayList<>();
            List<MediaDocument> failedDocs = new ArrayList<>();
            for (MediaDocument doc : batch) {
                lastMediaId = doc.getId();
                String key = doc.getStorageKey();
                if (key == null || key.isBlank()) {
                    purgedDocs.add(doc);
                    continue;
                }
                try {
                    storageProvider.delete(key);
                    purgedDocs.add(doc);
                } catch (Exception ex) {
                    lastFailure = ex;
                    log.error("[Account Purge] Failed physical delete for {} during user {} purge (retaining doc for retry): {}",
                            key, userId, ex.getMessage());
                    if (doc.getDeletedAt() == null) {
                        doc.setDeletedAt(now);
                    }
                    doc.setPermanentlyDeletedAt(now);
                    doc.setUpdatedAt(now);
                    failedDocs.add(doc);
                }
            }
            if (!purgedDocs.isEmpty()) {
                mediaRepository.deleteAll(purgedDocs);
                totalPurgedDocs += purgedDocs.size();
            }
            if (!failedDocs.isEmpty()) {
                mediaRepository.saveAll(failedDocs);
                totalFailedDocs += failedDocs.size();
            }
            if (batch.size() < safeBatchSize) {
                break;
            }
        }

        String lastSessionId = null;
        while (true) {
            List<UploadSessionDocument> sessions = fetchNextSessionBatch(userId, lastSessionId, safeBatchSize);
            if (sessions.isEmpty()) {
                break;
            }
            List<UploadSessionDocument> purgedSessions = new ArrayList<>();
            for (UploadSessionDocument session : sessions) {
                lastSessionId = session.getId();
                try {
                    storageProvider.deleteChunkSession(session.getTempDirKey());
                    purgedSessions.add(session);
                } catch (Exception ex) {
                    lastFailure = ex;
                    totalFailedSessions++;
                    log.error("[Account Purge] Failed deleting temp chunk dir {} during user {} purge (retaining session for retry): {}",
                            session.getTempDirKey(), userId, ex.getMessage());
                }
            }
            if (!purgedSessions.isEmpty()) {
                uploadSessionRepository.deleteAll(purgedSessions);
            }
            if (sessions.size() < safeBatchSize) {
                break;
            }
        }

        if (totalFailedDocs > 0 || totalFailedSessions > 0) {
            throw new MediaProcessingException(
                    "Physical purge incomplete for user " + userId
                            + ": failedFiles=" + totalFailedDocs
                            + ", failedSessions=" + totalFailedSessions,
                    lastFailure);
        }

        ledgerRepository.deleteAllByUserId(userId);
        log.info("[Account Purge] Purged {} media documents and all ledger/session artifacts for user {}",
                totalPurgedDocs, userId);
        return totalPurgedDocs;
    }

    private List<MediaDocument> fetchNextMediaBatch(String userId, String lastId, int limit) {
        Criteria criteria = Criteria.where("userId").is(userId);
        if (lastId != null) {
            criteria = new Criteria().andOperator(criteria, buildIdCursorCriteria(lastId));
        }
        Query query = Query.query(criteria)
                .with(Sort.by(Sort.Order.asc("_id")))
                .limit(limit);
        return mongoTemplate.find(query, MediaDocument.class);
    }

    private List<UploadSessionDocument> fetchNextSessionBatch(String userId, String lastId, int limit) {
        Criteria criteria = Criteria.where("userId").is(userId);
        if (lastId != null) {
            criteria = new Criteria().andOperator(criteria, buildIdCursorCriteria(lastId));
        }
        Query query = Query.query(criteria)
                .with(Sort.by(Sort.Order.asc("_id")))
                .limit(limit);
        return mongoTemplate.find(query, UploadSessionDocument.class);
    }

    private Criteria buildIdCursorCriteria(String lastId) {
        return ObjectId.isValid(lastId)
                ? Criteria.where("_id").gt(new ObjectId(lastId))
                : Criteria.where("_id").gt(lastId);
    }
}
