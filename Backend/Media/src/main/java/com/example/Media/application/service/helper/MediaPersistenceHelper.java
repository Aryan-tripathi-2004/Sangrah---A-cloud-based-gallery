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
        Instant now = Instant.now();

        MediaType mediaType = (mimeType != null && mimeType.startsWith("video/"))
                ? MediaType.VIDEO
                : MediaType.IMAGE;

        ClassificationTag classificationTag = domainClassifier.resolveClassificationTag(domain, requestedTag);
        MediaDomain canonicalDomain = domainClassifier.normalizeDomain(domain);
        String resolvedEntityName = domainClassifier.resolveDefaultEntityName(classificationTag, canonicalDomain, entityName);
        String safeFileName = domainClassifier.sanitizeFileName(file.getOriginalFilename());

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
                .sizeBytes(file.getSize())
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
                .uploadedAt(now)
                .createdAt(now)
                .updatedAt(now)
                .build();

        mediaRepository.save(mediaDoc);

        StorageUsageLedgerDocument ledgerEntry = StorageUsageLedgerDocument.builder()
                .userId(userId)
                .domain(canonicalDomain)
                .domainRefId(mediaDoc.getId())
                .sizeBytes(file.getSize())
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
                .sourceService("MediaService")
                .createdAt(now)
                .build();

        ledgerRepository.save(ledgerEntry);
        log.info("[Media Upload] MediaDocument {} & ledger recorded (domain={}, tag={})",
                mediaDoc.getId(), canonicalDomain, classificationTag);
        return mediaMapper.toResponse(mediaDoc);
    }
}
