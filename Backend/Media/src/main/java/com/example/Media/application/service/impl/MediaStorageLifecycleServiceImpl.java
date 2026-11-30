package com.example.Media.application.service.impl;

import com.example.Media.api.dto.response.MediaDeleteResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.helper.MediaPersistenceHelper;
import com.example.Media.application.service.interfaces.IAsyncStoragePurgeWorker;
import com.example.Media.application.service.interfaces.IMediaAuthorizationService;
import com.example.Media.application.service.interfaces.IMediaDomainClassifier;
import com.example.Media.application.service.interfaces.IMediaStorageLifecycleService;
import com.example.Media.application.service.interfaces.IMediaTelemetryService;
import com.example.Media.application.service.interfaces.IMimeTypeDetector;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.infrastructure.persistence.repository.StorageUsageLedgerRepository;
import com.example.Media.infrastructure.storage.StorageProvider;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploaderRole;
import com.example.Media.shared.exception.DomainValidationException;
import com.example.Media.shared.exception.MediaProcessingException;
import com.example.Media.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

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

    @Value("${media.storage.limit.bytes:10737418240}")
    private long storageLimitBytes;

    @Value("${media.upload.max-size:104857600}")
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
        Optional<MediaDocument> duplicate = findDuplicateMedia(userId, canonicalDomain, resolvedTag, entityRefId, checksum);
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

        try {
            return mediaPersistenceHelper.persistMediaRecords(
                    userId, canonicalDomain, entityRefId, file, checksum, mimeType, storageKey, storageProviderName,
                    entityName, uploaderUserId, uploaderName, uploaderRole, customTags, resolvedTag);
        } catch (Exception e) {
            log.error("Metadata persistence failed, cleaning up orphaned storage key {}: {}", storageKey, e.getMessage());
            try {
                storageProvider.delete(storageKey);
            } catch (Exception cleanupEx) {
                log.error("Failed to clean up orphaned binary key={}: {}", storageKey, cleanupEx.getMessage());
            }
            throw e;
        }
    }

    @Override
    public MediaDeleteResponse softDelete(String mediaId, String callerUserId, String role, String deletedByName) {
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

        Instant now = Instant.now();
        String keyToPurge = mediaDoc.getStorageKey();

        // Mark permanently purged in DB BEFORE async physical deletion so Recycle Bin / restore reject immediately,
        // while preserving storageKey until AsyncStoragePurgeWorker (or GC fallback) confirms disk deletion.
        if (mediaDoc.getDeletedAt() == null) {
            mediaDoc.setDeletedAt(now);
        }
        mediaDoc.setPermanentlyDeletedAt(now);
        mediaDoc.setDeletedByUserId(callerUserId);
        mediaDoc.setUpdatedAt(now);
        mediaRepository.save(mediaDoc);

        List<StorageUsageLedgerDocument> ledgerEntries = ledgerRepository.findByDomainRefId(mediaId);
        if (!ledgerEntries.isEmpty()) {
            for (StorageUsageLedgerDocument entry : ledgerEntries) {
                if (entry.isActive()) {
                    entry.setEndAt(now);
                }
                entry.setPermanentlyDeletedAt(now);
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
        long currentUsage = telemetryService.getStorageUsageBytes(userId);
        if (currentUsage + additionalBytes > storageLimitBytes) {
            log.warn("Quota exceeded for user {}: current={} + requested={} > limit={}",
                    userId, currentUsage, additionalBytes, storageLimitBytes);
            throw new DomainValidationException("Storage quota exceeded");
        }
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

    private Optional<MediaDocument> findDuplicateMedia(
            String userId,
            MediaDomain domain,
            ClassificationTag classificationTag,
            String entityRefId,
            String checksum) {
        if (entityRefId != null && !entityRefId.isBlank()) {
            Optional<MediaDocument> scopedMatch = mediaRepository
                    .findFirstByUserIdAndDomainAndEntityRefIdAndClassificationTagAndChecksumSha256AndDeletedAtIsNull(
                            userId, domain, entityRefId, classificationTag, checksum);
            if (scopedMatch.isPresent()) {
                return scopedMatch;
            }
            if (classificationTag == ClassificationTag.EVENT_COVER) {
                return mediaRepository.findFirstByUserIdAndDomainAndEntityRefIdAndChecksumSha256AndDeletedAtIsNull(
                        userId, MediaDomain.EVENT_COVER, entityRefId, checksum);
            }
            return Optional.empty();
        }
        return mediaRepository
                .findFirstByUserIdAndDomainAndEntityRefIdIsNullAndClassificationTagAndChecksumSha256AndDeletedAtIsNull(
                        userId, domain, classificationTag, checksum);
    }
}
