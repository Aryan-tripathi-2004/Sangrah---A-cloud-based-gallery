package com.example.Media.application.service.impl;

import com.example.Media.api.dto.request.ChunkUploadInitRequest;
import com.example.Media.api.dto.response.ChunkUploadSessionResponse;
import com.example.Media.api.dto.response.MediaResponse;
import com.example.Media.application.service.helper.MediaPersistenceHelper;
import com.example.Media.application.service.interfaces.IChunkedUploadService;
import com.example.Media.application.service.interfaces.IMediaDomainClassifier;
import com.example.Media.application.service.interfaces.IMediaQuotaService;
import com.example.Media.application.service.interfaces.IMediaTelemetryService;
import com.example.Media.application.service.interfaces.IMimeTypeDetector;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.infrastructure.persistence.document.UploadSessionDocument;
import com.example.Media.infrastructure.persistence.repository.MediaRepository;
import com.example.Media.infrastructure.persistence.repository.UploadSessionRepository;
import com.example.Media.infrastructure.storage.StorageProvider;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploadSessionStatus;
import com.example.Media.shared.exception.DomainValidationException;
import com.example.Media.shared.exception.MediaProcessingException;
import com.example.Media.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class ChunkedUploadServiceImpl implements IChunkedUploadService {

    private final UploadSessionRepository uploadSessionRepository;
    private final MediaRepository mediaRepository;
    private final StorageProvider storageProvider;
    private final IMimeTypeDetector mimeTypeDetector;
    private final IMediaDomainClassifier domainClassifier;
    private final IMediaQuotaService mediaQuotaService;
    private final IMediaTelemetryService telemetryService;
    private final MediaPersistenceHelper mediaPersistenceHelper;
    private final MediaMapper mediaMapper;
    private final MongoTemplate mongoTemplate;

    @Value("${media.upload.max-size:10737418240}")
    private long maxFileSizeBytes;

    @Value("${media.upload.chunk-size-bytes:10485760}")
    private long chunkSizeBytes;

    @Value("${sangrah.storage.provider:LOCAL}")
    private String storageProviderName;

    @Override
    public ChunkUploadSessionResponse initSession(ChunkUploadInitRequest request) {
        if (request.getUserId() == null || request.getUserId().isBlank()) {
            throw new DomainValidationException("Upload session owner userId is required");
        }
        if (request.getDeclaredSizeBytes() > maxFileSizeBytes) {
            throw new DomainValidationException(
                    "File size exceeds maximum allowed limit (" + maxFileSizeBytes + " bytes)");
        }
        mimeTypeDetector.preValidateExtensionOrMime(request.getOriginalFileName(), request.getDeclaredMimeType());
        mediaQuotaService.enforceUploadQuota(request.getUserId(), request.getDeclaredSizeBytes());

        long effectiveChunkSize = Math.max(1024L * 1024L, chunkSizeBytes);
        int totalChunks = (int) ((request.getDeclaredSizeBytes() + effectiveChunkSize - 1) / effectiveChunkSize);
        Instant now = Instant.now();

        UploadSessionDocument doc = UploadSessionDocument.builder()
                .userId(request.getUserId())
                .domain(domainClassifier.normalizeDomain(request.getDomain()))
                .entityRefId(request.getEntityRefId())
                .entityName(request.getEntityName())
                .classificationTag(request.getClassificationTag())
                .originalFileName(domainClassifier.sanitizeFileName(request.getOriginalFileName()))
                .declaredMimeType(request.getDeclaredMimeType())
                .declaredSizeBytes(request.getDeclaredSizeBytes())
                .chunkSizeBytes(effectiveChunkSize)
                .totalChunks(totalChunks)
                .receivedChunks(new HashSet<>())
                .tempDirKey(UUID.randomUUID().toString())
                .status(UploadSessionStatus.INITIATED)
                .batchId(request.getBatchId())
                .uploaderUserId(request.getUploaderUserId())
                .uploaderName(request.getUploaderName())
                .uploaderRole(request.getUploaderRole())
                .customTags(request.getCustomTags())
                .createdAt(now)
                .updatedAt(now)
                .expiresAt(now.plus(24, ChronoUnit.HOURS))
                .build();

        uploadSessionRepository.save(doc);
        return toResponse(doc);
    }

    @Override
    public ChunkUploadSessionResponse uploadChunk(String sessionId, String userId, int chunkIndex,
                                                  InputStream chunkStream, long contentLength) {
        UploadSessionDocument session = findAuthorizedSession(sessionId, userId);

        if (session.getStatus() == UploadSessionStatus.COMPLETED || session.getStatus() == UploadSessionStatus.ABORTED) {
            throw new DomainValidationException("Upload session is already closed (" + session.getStatus() + ")");
        }
        if (chunkIndex < 0 || chunkIndex >= session.getTotalChunks()) {
            throw new DomainValidationException("Invalid chunk index " + chunkIndex + " for totalChunks=" + session.getTotalChunks());
        }
        if (contentLength == 0 || contentLength > session.getChunkSizeBytes()) {
            throw new DomainValidationException(contentLength == 0
                    ? "Chunk payload cannot be empty"
                    : "Chunk payload exceeds configured chunk size limit");
        }

        // Atomically reserve a write slot only while INITIATED or UPLOADING so upload cannot race ASSEMBLING
        Query reserveQuery = Query.query(new Criteria().andOperator(
                Criteria.where("_id").is(sessionId),
                Criteria.where("status").in(UploadSessionStatus.INITIATED, UploadSessionStatus.UPLOADING),
                new Criteria().orOperator(
                        Criteria.where("userId").is(userId),
                        Criteria.where("uploaderUserId").is(userId))));
        Update reserveUpdate = new Update()
                .inc("inFlightChunkUploads", 1)
                .set("status", UploadSessionStatus.UPLOADING)
                .set("updatedAt", Instant.now());

        UploadSessionDocument reserved = mongoTemplate.findAndModify(
                reserveQuery, reserveUpdate, FindAndModifyOptions.options().returnNew(true), UploadSessionDocument.class);
        if (reserved == null) {
            UploadSessionDocument latest = findAuthorizedSession(sessionId, userId);
            if (latest.getStatus() == UploadSessionStatus.ASSEMBLING) {
                throw new IllegalStateException("Upload session is already being finalized");
            }
            throw new DomainValidationException("Upload session is already closed (" + latest.getStatus() + ")");
        }

        boolean committed = false;
        try {
            try {
                storageProvider.saveChunk(reserved.getTempDirKey(), chunkIndex, chunkStream, reserved.getChunkSizeBytes());
            } catch (StorageProvider.ChunkLimitExceededException | StorageProvider.EmptyChunkException ex) {
                throw new DomainValidationException(ex.getMessage());
            } catch (IOException ex) {
                throw new MediaProcessingException("Failed saving chunk " + chunkIndex + ": " + ex.getMessage(), ex);
            }

            Query commitQuery = Query.query(new Criteria().andOperator(
                    Criteria.where("_id").is(sessionId),
                    Criteria.where("status").in(UploadSessionStatus.INITIATED, UploadSessionStatus.UPLOADING)));
            Update commitUpdate = new Update()
                    .addToSet("receivedChunks", chunkIndex)
                    .inc("inFlightChunkUploads", -1)
                    .set("updatedAt", Instant.now());

            UploadSessionDocument updated = mongoTemplate.findAndModify(
                    commitQuery, commitUpdate, FindAndModifyOptions.options().returnNew(true), UploadSessionDocument.class);
            committed = updated != null;
            return toResponse(updated != null ? updated : reserved);
        } finally {
            if (!committed) {
                releaseInFlightChunkUpload(sessionId);
            }
        }
    }

    @Override
    public ChunkUploadSessionResponse getSessionStatus(String sessionId, String userId) {
        UploadSessionDocument session = findAuthorizedSession(sessionId, userId);
        return toResponse(session);
    }

    @Override
    public MediaResponse completeSession(String sessionId, String userId) {
        UploadSessionDocument session = findAuthorizedSession(sessionId, userId);

        if (session.getStatus() == UploadSessionStatus.COMPLETED && session.getCompletedMediaId() != null) {
            MediaDocument existing = mediaRepository.findById(session.getCompletedMediaId())
                    .orElseThrow(() -> new ResourceNotFoundException("Completed media not found: " + session.getCompletedMediaId()));
            return mediaMapper.toResponse(existing);
        }
        if (session.getStatus() == UploadSessionStatus.ABORTED) {
            throw new DomainValidationException("Upload session was aborted");
        }

        for (int i = 0; i < session.getTotalChunks(); i++) {
            if (!session.getReceivedChunks().contains(i)) {
                throw new DomainValidationException("Cannot finalize upload; missing chunk index " + i);
            }
        }

        String storageOwnerUserId = (session.getUserId() != null && !session.getUserId().isBlank())
                ? session.getUserId()
                : userId;
        mediaQuotaService.enforceUploadQuota(storageOwnerUserId, session.getDeclaredSizeBytes());

        Query claimQuery = Query.query(new Criteria().andOperator(
                Criteria.where("_id").is(sessionId),
                Criteria.where("status").in(UploadSessionStatus.INITIATED, UploadSessionStatus.UPLOADING),
                new Criteria().orOperator(
                        Criteria.where("inFlightChunkUploads").lte(0),
                        Criteria.where("inFlightChunkUploads").is(null)),
                new Criteria().orOperator(
                        Criteria.where("userId").is(userId),
                        Criteria.where("uploaderUserId").is(userId))));
        Update claimUpdate = new Update()
                .set("status", UploadSessionStatus.ASSEMBLING)
                .set("updatedAt", Instant.now());
        UploadSessionDocument claimed = mongoTemplate.findAndModify(
                claimQuery, claimUpdate, FindAndModifyOptions.options().returnNew(true), UploadSessionDocument.class);
        if (claimed == null) {
            UploadSessionDocument latest = findAuthorizedSession(sessionId, userId);
            if (latest.getStatus() == UploadSessionStatus.COMPLETED && latest.getCompletedMediaId() != null) {
                MediaDocument existing = mediaRepository.findById(latest.getCompletedMediaId())
                        .orElseThrow(() -> new ResourceNotFoundException("Completed media not found: " + latest.getCompletedMediaId()));
                return mediaMapper.toResponse(existing);
            }
            if (latest.getStatus() == UploadSessionStatus.ABORTED) {
                throw new DomainValidationException("Upload session was aborted");
            }
            if (latest.getInFlightChunkUploads() > 0) {
                throw new IllegalStateException("Chunk uploads are still in progress; retry finalization once uploads finish");
            }
            throw new IllegalStateException("Upload session is already being finalized concurrently");
        }

        String storageKey;
        try {
            storageKey = storageProvider.assembleChunks(
                    claimed.getTempDirKey(), claimed.getTotalChunks(), claimed.getOriginalFileName());
        } catch (IOException ex) {
            revertAssemblingStatus(sessionId);
            throw new MediaProcessingException("Failed assembling uploaded chunks: " + ex.getMessage(), ex);
        }

        try {
            Path assembledPath = storageProvider.resolvePath(storageKey);
            long actualSize = Files.size(assembledPath);
            if (actualSize <= 0 || actualSize > maxFileSizeBytes) {
                throw new DomainValidationException("Assembled file size out of allowed bounds: " + actualSize);
            }
            if (actualSize > claimed.getDeclaredSizeBytes()) {
                mediaQuotaService.enforceUploadQuota(storageOwnerUserId, actualSize);
            }

            String mimeType = mimeTypeDetector.detectAndValidateMimeType(assembledPath, claimed.getOriginalFileName());
            String checksum = mimeTypeDetector.calculateSha256Checksum(assembledPath);

            MediaDomain canonicalDomain = domainClassifier.normalizeDomain(claimed.getDomain());
            ClassificationTag resolvedTag = domainClassifier.resolveClassificationTag(
                    claimed.getDomain(), claimed.getClassificationTag());

            Optional<MediaDocument> duplicate = mediaPersistenceHelper.findDuplicateMedia(
                    storageOwnerUserId, canonicalDomain, resolvedTag, claimed.getEntityRefId(), checksum);
            if (duplicate.isPresent()) {
                deleteStorageKeyQuietly(storageKey);
                claimed.setStatus(UploadSessionStatus.COMPLETED);
                claimed.setCompletedMediaId(duplicate.get().getId());
                claimed.setUpdatedAt(Instant.now());
                uploadSessionRepository.save(claimed);
                deleteChunkSessionQuietly(claimed.getTempDirKey());
                return mediaMapper.toResponse(duplicate.get());
            }

            MediaResponse saved = mediaPersistenceHelper.persistMediaRecordsFromMetadata(
                    storageOwnerUserId,
                    canonicalDomain,
                    claimed.getEntityRefId(),
                    claimed.getOriginalFileName(),
                    actualSize,
                    checksum,
                    mimeType,
                    storageKey,
                    storageProviderName,
                    claimed.getEntityName(),
                    claimed.getUploaderUserId(),
                    claimed.getUploaderName(),
                    claimed.getUploaderRole(),
                    claimed.getCustomTags(),
                    resolvedTag,
                    claimed.getBatchId());

            claimed.setStatus(UploadSessionStatus.COMPLETED);
            claimed.setCompletedMediaId(saved.id());
            claimed.setUpdatedAt(Instant.now());
            uploadSessionRepository.save(claimed);
            deleteChunkSessionQuietly(claimed.getTempDirKey());

            mediaQuotaService.notifyThresholdAfterUpload(
                    storageOwnerUserId, telemetryService.getStorageUsageBytes(storageOwnerUserId));
            return saved;
        } catch (Exception ex) {
            deleteStorageKeyQuietly(storageKey);
            revertAssemblingStatus(sessionId);
            throw ex instanceof RuntimeException re ? re : new MediaProcessingException("Chunked upload completion failed", ex);
        }
    }

    private void releaseInFlightChunkUpload(String sessionId) {
        Query releaseQuery = Query.query(Criteria.where("_id").is(sessionId).and("inFlightChunkUploads").gt(0));
        Update releaseUpdate = new Update()
                .inc("inFlightChunkUploads", -1)
                .set("updatedAt", Instant.now());
        mongoTemplate.findAndModify(releaseQuery, releaseUpdate, UploadSessionDocument.class);
    }

    private void revertAssemblingStatus(String sessionId) {
        Query revertQuery = Query.query(Criteria.where("_id").is(sessionId).and("status").is(UploadSessionStatus.ASSEMBLING));
        Update revertUpdate = new Update()
                .set("status", UploadSessionStatus.UPLOADING)
                .set("updatedAt", Instant.now());
        mongoTemplate.findAndModify(revertQuery, revertUpdate, UploadSessionDocument.class);
    }

    @Override
    public void abortSession(String sessionId, String userId) {
        UploadSessionDocument session = findAuthorizedSession(sessionId, userId);
        session.setStatus(UploadSessionStatus.ABORTED);
        session.setUpdatedAt(Instant.now());
        uploadSessionRepository.save(session);
        deleteChunkSessionQuietly(session.getTempDirKey());
    }

    /**
     * Authorizes chunk session access for either the storage owner ({@code userId}) or the delegated uploader
     * ({@code uploaderUserId}), failing closed when the actor identifier is missing or blank so MongoDB
     * {@code null} matching cannot bypass session ownership.
     */
    private UploadSessionDocument findAuthorizedSession(String sessionId, String actorUserId) {
        if (actorUserId == null || actorUserId.isBlank()) {
            throw new ResourceNotFoundException("Upload session not found: " + sessionId);
        }
        return uploadSessionRepository.findByIdAndAuthorizedUser(sessionId, actorUserId)
                .orElseThrow(() -> new ResourceNotFoundException("Upload session not found: " + sessionId));
    }

    @Scheduled(cron = "${media.upload.cleanup-cron:0 */30 * * * *}")
    public void cleanupExpiredChunkSessions() {
        List<UploadSessionDocument> expired = uploadSessionRepository
                .findByExpiresAtBeforeAndStatusNot(Instant.now(), UploadSessionStatus.COMPLETED);
        List<UploadSessionDocument> cleaned = new ArrayList<>();
        for (UploadSessionDocument session : expired) {
            try {
                storageProvider.deleteChunkSession(session.getTempDirKey());
                cleaned.add(session);
            } catch (Exception ex) {
                log.warn("Failed deleting temporary chunk dir {} (retaining session {} for retry): {}",
                        session.getTempDirKey(), session.getId(), ex.getMessage());
            }
        }
        if (!cleaned.isEmpty()) {
            uploadSessionRepository.deleteAll(cleaned);
            log.info("Cleaned up {} expired chunk upload sessions", cleaned.size());
        }
    }

    private void deleteStorageKeyQuietly(String storageKey) {
        try {
            storageProvider.delete(storageKey);
        } catch (Exception ex) {
            log.warn("Failed cleaning orphaned assembled blob {}: {}", storageKey, ex.getMessage());
        }
    }

    private void deleteChunkSessionQuietly(String tempDirKey) {
        try {
            storageProvider.deleteChunkSession(tempDirKey);
        } catch (Exception ex) {
            log.warn("Failed deleting temporary chunk dir {}: {}", tempDirKey, ex.getMessage());
        }
    }

    private ChunkUploadSessionResponse toResponse(UploadSessionDocument doc) {
        List<Integer> uploaded = doc.getReceivedChunks() == null
                ? List.of()
                : doc.getReceivedChunks().stream().sorted(Comparator.naturalOrder()).toList();
        return ChunkUploadSessionResponse.builder()
                .sessionId(doc.getId())
                .status(doc.getStatus())
                .chunkSizeBytes(doc.getChunkSizeBytes())
                .totalChunks(doc.getTotalChunks())
                .uploadedChunks(uploaded)
                .declaredSizeBytes(doc.getDeclaredSizeBytes())
                .originalFileName(doc.getOriginalFileName())
                .expiresAt(doc.getExpiresAt())
                .batchId(doc.getBatchId())
                .build();
    }
}
