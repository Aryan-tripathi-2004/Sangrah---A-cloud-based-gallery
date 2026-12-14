package com.example.Media.application.service.helper;

import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.interfaces.IMediaDomainClassifier;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.infrastructure.persistence.repository.StorageUsageLedgerRepository;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.MediaType;
import com.example.Media.shared.enums.UploaderRole;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Helper bean owning atomic persistence of newly uploaded MediaDocument and StorageUsageLedgerDocument.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MediaPersistenceHelper {

    private final MediaRepository mediaRepository;
    private final StorageUsageLedgerRepository ledgerRepository;
    private final MediaMapper mediaMapper;
    private final IMediaDomainClassifier domainClassifier;

    @Transactional
    public MediaResponse persistMediaRecords(
            String userId,
            MediaDomain domain,
            String entityRefId,
            MultipartFile file,
            String checksum,
            String mimeType,
            String storageKey,
            String storageProviderName,
            String entityName,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole,
            List<String> customTags,
            ClassificationTag requestedTag) {
        return persistMediaRecordsFromMetadata(
                userId, domain, entityRefId,
                file.getOriginalFilename(), file.getSize(),
                checksum, mimeType, storageKey, storageProviderName,
                entityName, uploaderUserId, uploaderName, uploaderRole,
                customTags, requestedTag, null);
    }

    @Transactional
    public MediaResponse persistMediaRecordsFromMetadata(
            String userId,
            MediaDomain domain,
            String entityRefId,
            String originalFileName,
            long sizeBytes,
            String checksum,
            String mimeType,
            String storageKey,
            String storageProviderName,
            String entityName,
            String uploaderUserId,
            String uploaderName,
            UploaderRole uploaderRole,
            List<String> customTags,
            ClassificationTag requestedTag,
            String batchId) {
        Instant now = Instant.now();

        MediaType mediaType = (mimeType != null && mimeType.startsWith("video/"))
                ? MediaType.VIDEO
                : MediaType.IMAGE;

        ClassificationTag classificationTag = domainClassifier.resolveClassificationTag(domain, requestedTag);
        MediaDomain canonicalDomain = domainClassifier.normalizeDomain(domain);
        String resolvedEntityName = domainClassifier.resolveDefaultEntityName(classificationTag, canonicalDomain, entityName);
        String safeFileName = domainClassifier.sanitizeFileName(originalFileName);

        String resolvedUploaderUserId = (uploaderUserId != null && !uploaderUserId.isBlank()) ? uploaderUserId : userId;
        String resolvedUploaderName = (uploaderName != null && !uploaderName.isBlank()) ? uploaderName : resolvedUploaderUserId;
        UploaderRole resolvedUploaderRole = uploaderRole != null ? uploaderRole : UploaderRole.OWNER;

        MediaDocument mediaDoc = MediaDocument.builder()
                .userId(userId)
                .domain(canonicalDomain)
                .entityRefId(entityRefId)
                .fileName(safeFileName)
                .originalFileName(safeFileName)
                .mimeType(mimeType)
                .sizeBytes(sizeBytes)
                .storageKey(storageKey)
                .storageProvider(storageProviderName)
                .checksumSha256(checksum)
                .contentType(mimeType)
                .mediaType(mediaType)
                .classificationTag(classificationTag)
                .entityName(resolvedEntityName)
                .uploaderUserId(resolvedUploaderUserId)
                .uploaderName(resolvedUploaderName)
                .uploaderRole(resolvedUploaderRole)
                .customTags(customTags)
                .batchId(batchId)
                .uploadedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();

        mediaRepository.save(mediaDoc);

        StorageUsageLedgerDocument ledgerEntry = StorageUsageLedgerDocument.builder()
                .userId(userId)
                .domain(canonicalDomain)
                .domainRefId(mediaDoc.getId())
                .sizeBytes(sizeBytes)
                .startAt(now)
                .mediaType(mediaType)
                .classificationTag(classificationTag)
                .entityRefId(entityRefId)
                .entityName(resolvedEntityName)
                .fileName(safeFileName)
                .mimeType(mimeType)
                .uploaderUserId(resolvedUploaderUserId)
                .uploaderName(resolvedUploaderName)
                .uploaderRole(resolvedUploaderRole)
                .customTags(customTags)
                .batchId(batchId)
                .sourceService("MediaService")
                .createdAt(now)
                .build();

        ledgerRepository.save(ledgerEntry);
        log.info("[Media Upload] MediaDocument {} & ledger recorded (domain={}, tag={}, batchId={})",
                mediaDoc.getId(), canonicalDomain, classificationTag, batchId);
        return mediaMapper.toResponse(mediaDoc);
    }

    public Optional<MediaDocument> findDuplicateMedia(
            String userId,
            MediaDomain domain,
            ClassificationTag classificationTag,
            String entityRefId,
            String checksum) {
        if (checksum == null || checksum.isBlank()) {
            return Optional.empty();
        }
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
