package com.example.Gallery.application.service.impl;

import com.example.Gallery.api.dto.request.BulkMediaActionRequest;
import com.example.Gallery.api.dto.request.GalleryChunkUploadInitRequest;
import com.example.Gallery.api.dto.request.ShareToEventRequest;
import com.example.Gallery.api.dto.request.UpdateGalleryMediaRequest;
import com.example.Gallery.api.dto.response.GalleryChunkUploadSessionResponse;
import com.example.Gallery.api.dto.response.GalleryCountsResponse;
import com.example.Gallery.api.dto.response.GalleryMediaListResponse;
import com.example.Gallery.api.dto.response.MediaDeleteResponse;
import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.api.dto.response.QuotaResponse;
import com.example.Gallery.api.dto.response.ShareToEventResponse;
import com.example.Gallery.api.dto.response.StorageUsageResponse;
import com.example.Gallery.application.service.helper.GalleryPersistenceHelper;
import com.example.Gallery.application.service.interfaces.IGalleryMediaService;
import com.example.Gallery.infrastructure.client.EventInternalClient;
import com.example.Gallery.infrastructure.client.MediaServiceClient;
import com.example.Gallery.infrastructure.client.MediaStreamProxyClient;
import com.example.Gallery.infrastructure.client.dto.ChunkUploadInitInternalRequest;
import com.example.Gallery.infrastructure.client.dto.MediaServiceDetailResponse;
import com.example.Gallery.infrastructure.client.dto.MediaServiceUploadResponse;
import com.example.Gallery.infrastructure.mapper.GalleryMediaMapper;
import com.example.Gallery.infrastructure.persistence.document.GalleryMediaDocument;
import com.example.Gallery.infrastructure.persistence.document.OrphanedMediaLogDocument;
import com.example.Gallery.infrastructure.persistence.repository.GalleryMediaRepository;
import com.example.Gallery.infrastructure.persistence.repository.OrphanedMediaLogRepository;
import com.example.Gallery.infrastructure.persistence.repository.StorageTypeAggregationResult;
import com.example.Gallery.shared.enums.MediaType;
import com.example.Gallery.shared.enums.OrphanedMediaStatus;
import com.example.Gallery.shared.enums.Visibility;
import com.example.Gallery.shared.exception.DomainValidationException;
import com.example.Gallery.shared.exception.MediaProcessingException;
import com.example.Gallery.shared.exception.ResourceNotFoundException;
import com.example.Gallery.shared.util.PurgeWindowGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Slf4j
@Service
@RequiredArgsConstructor
public class GalleryMediaServiceImpl implements IGalleryMediaService {

    private final GalleryMediaRepository mediaRepository;
    private final MediaServiceClient mediaServiceClient;
    private final GalleryMediaMapper galleryMediaMapper;
    private final OrphanedMediaLogRepository orphanedMediaLogRepository;
    private final GalleryPersistenceHelper galleryPersistenceHelper;
    private final MediaStreamProxyClient mediaStreamProxyClient;
    private final PurgeWindowGuard purgeWindowGuard;
    private final EventInternalClient eventInternalClient;
    private final MongoTemplate mongoTemplate;

    @Value("${media.storage.max-file-size}")
    private long maxFileSizeBytes;

    @Override
    public MediaItemResponse uploadMedia(String userId, MultipartFile file) {
        log.info("Starting upload workflow for user: {}, file: {}", userId, file.getOriginalFilename());

        if (file.isEmpty()) {
            throw new DomainValidationException("File cannot be empty");
        }

        if (file.getSize() > maxFileSizeBytes) {
            throw new DomainValidationException("File size exceeds maximum allowed size of " + (maxFileSizeBytes / 1024 / 1024) + "MB");
        }

        String contentType = file.getContentType();
        String originalFilename = file.getOriginalFilename();
        boolean isVideo = (contentType != null && contentType.startsWith("video/"))
                || (originalFilename != null && (originalFilename.toLowerCase().endsWith(".mp4")
                || originalFilename.toLowerCase().endsWith(".webm")
                || originalFilename.toLowerCase().endsWith(".mov")
                || originalFilename.toLowerCase().endsWith(".mkv")
                || originalFilename.toLowerCase().endsWith(".avi")));
        boolean isImage = (contentType != null && contentType.startsWith("image/"))
                || (originalFilename != null && (originalFilename.toLowerCase().endsWith(".jpg")
                || originalFilename.toLowerCase().endsWith(".jpeg")
                || originalFilename.toLowerCase().endsWith(".png")
                || originalFilename.toLowerCase().endsWith(".gif")
                || originalFilename.toLowerCase().endsWith(".webp")
                || originalFilename.toLowerCase().endsWith(".jfif")));

        if (!isVideo && !isImage) {
            throw new DomainValidationException("Only image and video files are supported");
        }

        MediaType mediaType = isVideo ? MediaType.VIDEO : MediaType.IMAGE;

        log.info("Forwarding file to Media Service: {}", file.getOriginalFilename());
        MediaServiceUploadResponse mediaResponse;
        try {
            mediaResponse = mediaServiceClient.uploadMedia(file, "GALLERY", null, userId);
            log.info("Media Service upload successful, mediaId: {}", mediaResponse.id());
        } catch (Exception e) {
            log.error("Failed to upload to Media Service: {}", e.getMessage(), e);
            throw new MediaProcessingException("Failed to upload media to storage service: " + e.getMessage(), e);
        }

        try {
            return galleryPersistenceHelper.persistMediaAndLedger(userId, file, mediaResponse, mediaType);
        } catch (Exception ex) {
            log.error("Failed to persist gallery media metadata for media {}. Compensating by deleting remote media: {}", mediaResponse.id(), ex.getMessage());
            try {
                mediaServiceClient.deleteMedia(mediaResponse.id(), userId);
                log.warn("🧹 Cleaned up orphaned remote media {} after local database failure", mediaResponse.id());
            } catch (Exception cleanupError) {
                log.error("Compensating deleteMedia failed for media {}: {}", mediaResponse.id(), cleanupError.getMessage(), cleanupError);
                try {
                    orphanedMediaLogRepository.save(OrphanedMediaLogDocument.builder()
                            .userId(userId)
                            .mediaId(mediaResponse.id())
                            .errorMessage(cleanupError.getMessage())
                            .status(OrphanedMediaStatus.PENDING)
                            .createdAt(Instant.now())
                            .build());
                } catch (Exception orphanLogError) {
                    log.error("Failed to persist orphaned media log for media {}: {}", mediaResponse.id(), orphanLogError.getMessage(), orphanLogError);
                }
            }
            throw ex;
        }
    }

    @Override
    public StorageUsageResponse getStorageUsage(String userId) {
        log.info("📊 Fetching storage usage for user: {}", userId);

        List<StorageTypeAggregationResult> typeBreakdown = mediaRepository.getStorageUsageByType(userId);
        long imageBytes = 0;
        long videoBytes = 0;
        long totalLocalBytes = 0;
        long totalCount = 0;

        for (StorageTypeAggregationResult row : typeBreakdown) {
            totalLocalBytes += row.totalBytes();
            totalCount += row.count();
            if ("IMAGE".equalsIgnoreCase(row._id())) {
                imageBytes += row.totalBytes();
            } else if ("VIDEO".equalsIgnoreCase(row._id())) {
                videoBytes += row.totalBytes();
            }
        }

        long finalTotalBytes = imageBytes + videoBytes;

        return StorageUsageResponse.builder()
                .totalBytesUsed(finalTotalBytes)
                .fileCount(totalCount)
                .breakdown(StorageUsageResponse.StorageBreakdown.builder()
                        .imageBytes(imageBytes)
                        .videoBytes(videoBytes)
                        .build())
                .formatted(StorageUsageResponse.StorageFormatted.builder()
                        .totalFormatted(formatBytes(finalTotalBytes))
                        .imageFormatted(formatBytes(imageBytes))
                        .videoFormatted(formatBytes(videoBytes))
                        .build())
                .message("Storage usage retrieved successfully")
                .build();
    }

    @Override
    public MediaItemResponse getMedia(String userId, String mediaId) {
        log.info("🔍 Fetching media {} for user {}", mediaId, userId);

        GalleryMediaDocument media = mediaRepository.findByIdAndUserId(mediaId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found or access denied"));

        return galleryMediaMapper.toMediaItemResponse(media);
    }

    @Override
    public Resource getMediaFile(String userId, String mediaId) {
        GalleryMediaDocument media = verifyAuthorizedActiveGalleryMedia(userId, mediaId);

        try {
            byte[] fileBytes = mediaServiceClient.getMediaFile(mediaId, userId);
            log.info("✅ File retrieved from Media Service: {} bytes", fileBytes.length);

            return new ByteArrayResource(fileBytes) {
                @Override
                public String getFilename() {
                    return media.getOriginalFileName();
                }
            };
        } catch (Exception e) {
            log.error("❌ Failed to fetch file from Media Service: {}", e.getMessage(), e);
            throw new MediaProcessingException("Unable to retrieve the requested media file due to an internal service error.", e);
        }
    }

    @Override
    public ResponseEntity<?> getMediaResponse(String userId, String mediaId, String acceptHeader) {
        return getMediaResponse(userId, mediaId, acceptHeader, null, false);
    }

    @Override
    public ResponseEntity<?> getMediaResponse(String userId, String mediaId, String acceptHeader, String rangeHeader, Boolean raw) {
        MediaItemResponse details = getMedia(userId, mediaId);

        boolean forceStream = Boolean.TRUE.equals(raw);
        if (!forceStream && acceptHeader != null && acceptHeader.contains(org.springframework.http.MediaType.APPLICATION_JSON_VALUE)
                && !acceptHeader.contains("image/") && !acceptHeader.contains("video/") && !acceptHeader.contains("*/*")) {
            return ResponseEntity.ok(details);
        }

        // getMedia() has already verified ownership; allow previewing active or Trash-staged items before purge.
        return mediaStreamProxyClient.streamFromMediaService(mediaId, userId, rangeHeader, Boolean.TRUE.equals(raw));
    }

    private GalleryMediaDocument verifyAuthorizedActiveGalleryMedia(String userId, String mediaId) {
        GalleryMediaDocument media = mediaRepository.findByIdAndUserId(mediaId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found or access denied"));
        if (media.isDeleted()) {
            throw new DomainValidationException("Media has been deleted");
        }
        return media;
    }

    @Override
    public MediaDeleteResponse deleteMedia(String userId, String mediaId) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Moving gallery media to Trash");
        log.info("Deleting media {} for user {}", mediaId, userId);

        GalleryMediaDocument media = mediaRepository.findByIdAndUserId(mediaId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found or access denied"));

        if (media.isDeleted()) {
            log.warn("Media already deleted: {}", mediaId);
            return new MediaDeleteResponse("Media already deleted", mediaId);
        }

        try {
            mediaServiceClient.deleteMedia(mediaId, userId);
            log.info("Media Service deletion confirmed");
        } catch (Exception e) {
            log.error("Delete failed on Media Service: {}", e.getMessage(), e);
            throw new MediaProcessingException("Unable to delete media file due to an internal service error.", e);
        }

        try {
            return galleryPersistenceHelper.performLocalMediaDeletion(media, mediaId);
        } catch (Exception localEx) {
            try {
                mediaServiceClient.restoreMedia(mediaId, userId);
            } catch (Exception compensateEx) {
                log.error("Compensating restoreMedia failed for {} after local delete failure: {}",
                        mediaId, compensateEx.getMessage(), compensateEx);
            }
            throw localEx;
        }
    }

    @Override
    public void restoreMedia(String mediaId, String userId) {
        log.info("♻️ [INTERNAL] Restoring gallery media {} for user: {}", mediaId, userId);
        if (userId == null || userId.isBlank()) {
            throw new SecurityException("Access denied: userId is required to restore gallery media");
        }
        var mediaOpt = mediaRepository.findById(mediaId);

        Instant now = Instant.now();
        if (mediaOpt.isPresent()) {
            GalleryMediaDocument doc = mediaOpt.get();
            if (!Objects.equals(doc.getUserId(), userId)) {
                throw new SecurityException("Access denied: user does not own this gallery media");
            }
            purgeWindowGuard.assertNotInNightlyPurgeWindow("Restoring gallery media from Trash");
        doc.setDeletedAt(null);
            doc.setUpdatedAt(now);
            mediaRepository.save(doc);
            log.info("✅ [INTERNAL] GalleryMediaDocument {} marked active", mediaId);
            return;
        }

        // Self-healing fallback: reconstruct metadata strictly when MediaService confirms same owner
        MediaServiceDetailResponse details;
        try {
            details = mediaServiceClient.getMediaDetails(mediaId);
        } catch (Exception ex) {
            log.error("❌ [INTERNAL] Failed to fetch media details for restore {}: {}", mediaId, ex.getMessage(), ex);
            throw new ResourceNotFoundException("GalleryMediaDocument not found for restore: " + mediaId);
        }

        if (details == null || details.id() == null) {
            throw new ResourceNotFoundException("Gallery media not found in MediaService: " + mediaId);
        }
        if (details.userId() != null && !Objects.equals(details.userId(), userId)) {
            throw new SecurityException("Access denied: Media asset belongs to another user");
        }
        String authoritativeUserId = details.userId() != null ? details.userId() : userId;

        mediaRepository.save(buildDocumentFromDetail(details, authoritativeUserId));
        log.info("✅ [INTERNAL] Reconstructed and restored GalleryMediaDocument {} for user {}", mediaId, authoritativeUserId);
    }

    @Override
    public MediaDeleteResponse permanentlyDeleteMedia(String userId, String mediaId) {
        GalleryMediaDocument media = mediaRepository.findByIdAndUserId(mediaId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found or access denied"));
        mediaServiceClient.permanentlyDeleteMedia(mediaId, userId);
        mediaRepository.delete(media);
        return new MediaDeleteResponse("Media permanently deleted", mediaId);
    }

    @Override
    public GalleryMediaListResponse listUserMedia(String userId) {
        return listUserMedia(userId, 0, 50, null, null, null, null, null, "newest");
    }

    @Override
    public GalleryMediaListResponse listUserMedia(String userId, int page, int size) {
        return listUserMedia(userId, page, size, null, null, null, null, null, "newest");
    }

    @Override
    public GalleryMediaListResponse listUserMedia(
            String userId, int page, int size,
            String type, Boolean favoritesOnly, Boolean trashed,
            Instant startDate, Instant endDate, String sort) {
        int validPage = Math.max(0, page);
        int validSize = Math.min(100, Math.max(1, size));

        Sort sortSpec = switch (sort != null ? sort.toLowerCase(Locale.ROOT) : "newest") {
            case "oldest" -> Sort.by(Sort.Direction.ASC, "uploadedAt");
            case "largest" -> Sort.by(Sort.Direction.DESC, "sizeBytes");
            case "smallest" -> Sort.by(Sort.Direction.ASC, "sizeBytes");
            default -> Sort.by(Sort.Direction.DESC, "uploadedAt");
        };
        Pageable pageable = PageRequest.of(validPage, validSize, sortSpec);

        Criteria criteria = Criteria.where("userId").is(userId);
        criteria = Boolean.TRUE.equals(trashed)
                ? criteria.and("deletedAt").ne(null)
                : criteria.and("deletedAt").is(null);

        if (type != null && !type.isBlank() && !"ALL".equalsIgnoreCase(type)) {
            if ("PHOTO".equalsIgnoreCase(type) || "IMAGE".equalsIgnoreCase(type)) {
                criteria = criteria.and("type").is(MediaType.IMAGE);
            } else if ("VIDEO".equalsIgnoreCase(type)) {
                criteria = criteria.and("type").is(MediaType.VIDEO);
            }
        }
        if (Boolean.TRUE.equals(favoritesOnly)) {
            criteria = criteria.and("isFavorite").is(true);
        }
        if (startDate != null && endDate != null) {
            criteria = criteria.and("uploadedAt").gte(startDate).lte(endDate);
        } else if (startDate != null) {
            criteria = criteria.and("uploadedAt").gte(startDate);
        } else if (endDate != null) {
            criteria = criteria.and("uploadedAt").lte(endDate);
        }

        long total = mongoTemplate.count(new Query(criteria), GalleryMediaDocument.class);
        List<MediaItemResponse> items = mongoTemplate.find(new Query(criteria).with(pageable), GalleryMediaDocument.class)
                .stream()
                .map(galleryMediaMapper::toMediaItemResponse)
                .toList();
        return GalleryMediaListResponse.from(new PageImpl<>(items, pageable, total));
    }

    @Override
    public GalleryCountsResponse getCounts(String userId) {
        long photos = mediaRepository.countByUserIdAndDeletedAtIsNullAndType(userId, MediaType.IMAGE);
        long videos = mediaRepository.countByUserIdAndDeletedAtIsNullAndType(userId, MediaType.VIDEO);
        long favorites = mediaRepository.countByUserIdAndDeletedAtIsNullAndIsFavoriteTrue(userId);
        long trash = mediaRepository.countByUserIdAndDeletedAtIsNotNull(userId);
        return new GalleryCountsResponse(photos, videos, favorites, trash, photos + videos);
    }

    @Override
    public MediaItemResponse updateMediaMetadata(String userId, String mediaId, UpdateGalleryMediaRequest request) {
        GalleryMediaDocument doc = verifyAuthorizedActiveGalleryMedia(userId, mediaId);
        if (request.description() != null) {
            doc.setDescription(request.description().trim());
        }
        if (request.isFavorite() != null) {
            doc.setIsFavorite(request.isFavorite());
        }
        if (request.tags() != null) {
            List<String> normalizedTags = request.tags().stream()
                    .filter(Objects::nonNull)
                    .map(String::trim)
                    .filter(s -> !s.isBlank())
                    .distinct()
                    .limit(20)
                    .toList();
            doc.setTags(normalizedTags);
        }
        doc.setUpdatedAt(Instant.now());
        return galleryMediaMapper.toMediaItemResponse(mediaRepository.save(doc));
    }

    @Override
    public MediaDeleteResponse bulkFavorite(String userId, BulkMediaActionRequest request) {
        boolean targetFav = request.isFavorite() == null || request.isFavorite();
        List<GalleryMediaDocument> docs = verifyOwnedBatch(userId, request.mediaIds()).stream()
                .filter(d -> !d.isDeleted())
                .toList();
        Instant now = Instant.now();
        for (GalleryMediaDocument doc : docs) {
            doc.setIsFavorite(targetFav);
            doc.setUpdatedAt(now);
        }
        if (!docs.isEmpty()) {
            mediaRepository.saveAll(docs);
        }
        return new MediaDeleteResponse(docs.size() + " item(s) updated", String.valueOf(docs.size()));
    }

    @Override
    public MediaDeleteResponse bulkDelete(String userId, BulkMediaActionRequest request) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Moving gallery media to Trash");
        List<GalleryMediaDocument> activeDocs = verifyOwnedBatch(userId, request.mediaIds()).stream()
                .filter(d -> !d.isDeleted())
                .toList();
        int deletedCount = 0;
        for (GalleryMediaDocument doc : activeDocs) {
            mediaServiceClient.deleteMedia(doc.getId(), userId);
            galleryPersistenceHelper.performLocalMediaDeletion(doc, doc.getId());
            deletedCount++;
        }
        return new MediaDeleteResponse(deletedCount + " item(s) moved to Trash", String.valueOf(deletedCount));
    }

    @Override
    public MediaDeleteResponse bulkRestore(String userId, BulkMediaActionRequest request) {
        purgeWindowGuard.assertNotInNightlyPurgeWindow("Restoring gallery media from Trash");
        List<GalleryMediaDocument> trashedDocs = verifyOwnedBatch(userId, request.mediaIds()).stream()
                .filter(GalleryMediaDocument::isDeleted)
                .toList();
        Instant now = Instant.now();
        List<GalleryMediaDocument> restored = new ArrayList<>();
        for (GalleryMediaDocument doc : trashedDocs) {
            mediaServiceClient.restoreMedia(doc.getId(), userId);
            doc.setDeletedAt(null);
            doc.setUpdatedAt(now);
            restored.add(doc);
        }
        if (!restored.isEmpty()) {
            mediaRepository.saveAll(restored);
        }
        return new MediaDeleteResponse(restored.size() + " item(s) restored", String.valueOf(restored.size()));
    }

    @Override
    public MediaDeleteResponse bulkPermanentDelete(String userId, BulkMediaActionRequest request) {
        List<GalleryMediaDocument> ownedDocs = verifyOwnedBatch(userId, request.mediaIds());
        for (GalleryMediaDocument doc : ownedDocs) {
            mediaServiceClient.permanentlyDeleteMedia(doc.getId(), userId);
        }
        mediaRepository.deleteAll(ownedDocs);
        return new MediaDeleteResponse(ownedDocs.size() + " item(s) permanently deleted", String.valueOf(ownedDocs.size()));
    }

    @Override
    public ResponseEntity<StreamingResponseBody> bulkDownloadZip(String userId, BulkMediaActionRequest request) {
        List<GalleryMediaDocument> docs = verifyOwnedBatch(userId, request.mediaIds()).stream()
                .filter(d -> !d.isDeleted())
                .toList();
        if (docs.isEmpty()) {
            throw new ResourceNotFoundException("No active gallery items selected for ZIP export");
        }
        StreamingResponseBody zipBody = outputStream -> {
            Set<String> usedNames = new HashSet<>();
            try (ZipOutputStream zos = new ZipOutputStream(outputStream)) {
                for (GalleryMediaDocument doc : docs) {
                    String safeName = deduplicateEntryName(sanitizeFileName(doc.getOriginalFileName()), usedNames);
                    zos.putNextEntry(new ZipEntry(safeName));
                    try (InputStream mediaStream = mediaStreamProxyClient.openStreamForZip(doc.getId(), userId)) {
                        mediaStream.transferTo(zos);
                    }
                    zos.closeEntry();
                }
                zos.finish();
            }
        };
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename("sangrah-gallery-selection.zip", StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CONTENT_TYPE, "application/zip")
                .body(zipBody);
    }

    @Override
    public GalleryChunkUploadSessionResponse initChunkUpload(String userId, GalleryChunkUploadInitRequest request) {
        if (request.declaredSizeBytes() > maxFileSizeBytes) {
            throw new DomainValidationException("File size exceeds maximum limit (" + formatBytes(maxFileSizeBytes) + ")");
        }
        ChunkUploadInitInternalRequest payload = new ChunkUploadInitInternalRequest(
                userId,
                "GALLERY",
                "GALLERY_MEDIA",
                "Personal Gallery",
                request.originalFileName(),
                request.declaredMimeType() != null ? request.declaredMimeType() : "",
                request.declaredSizeBytes(),
                userId,
                "OWNER");
        return mediaServiceClient.initChunkUpload(payload);
    }

    @Override
    public MediaItemResponse completeChunkUpload(String userId, String sessionId) {
        MediaServiceDetailResponse detail = mediaServiceClient.completeChunkUpload(sessionId, userId);
        if (detail == null || detail.id() == null) {
            throw new MediaProcessingException("Chunked upload completion returned empty metadata", null);
        }
        return mediaRepository.findByIdAndUserId(detail.id(), userId)
                .map(galleryMediaMapper::toMediaItemResponse)
                .orElseGet(() -> galleryMediaMapper.toMediaItemResponse(
                        mediaRepository.save(buildDocumentFromDetail(detail, userId))));
    }

    @Override
    public ShareToEventResponse shareToEvent(String userId, String mediaId, ShareToEventRequest request) {
        GalleryMediaDocument doc = verifyAuthorizedActiveGalleryMedia(userId, mediaId);
        return eventInternalClient.shareGalleryMediaToEvent(
                request.eventId(), userId, doc.getId(),
                doc.getOriginalFileName(), doc.getMimeType(), doc.getSizeBytes());
    }

    @Override
    public void purgeUserGalleryData(String userId) {
        mediaRepository.deleteAllByUserId(userId);
        orphanedMediaLogRepository.deleteAllByUserId(userId);
        log.info("[Account Purge] Deleted all Gallery metadata for user {}", userId);
    }

    @Override
    public QuotaResponse getQuota() {
        log.info("?? Fetching quota descriptor");
        return new QuotaResponse("Deprecated: Use /api/v1/gallery/storage-usage instead", 107374182400L, 0L, true, "/api/v1/gallery/storage-usage");
    }

    private List<GalleryMediaDocument> verifyOwnedBatch(String userId, List<String> mediaIds) {
        List<String> distinctIds = mediaIds.stream().filter(Objects::nonNull).distinct().toList();
        List<GalleryMediaDocument> found = mediaRepository.findByIdInAndUserId(distinctIds, userId);
        if (found.size() != distinctIds.size()) {
            throw new ResourceNotFoundException("One or more gallery items were not found or belong to another user");
        }
        return found;
    }

    private GalleryMediaDocument buildDocumentFromDetail(MediaServiceDetailResponse details, String fallbackUserId) {
        Instant now = Instant.now();
        String authoritativeUserId = details.userId() != null ? details.userId() : fallbackUserId;
        boolean isVideo = details.mimeType() != null && details.mimeType().toLowerCase(Locale.ROOT).startsWith("video/");
        return GalleryMediaDocument.builder()
                .id(details.id())
                .userId(authoritativeUserId)
                .ownerUserId(authoritativeUserId)
                .originalFileName(details.originalFileName() != null ? details.originalFileName() : "media")
                .mimeType(details.mimeType())
                .sizeBytes(details.sizeBytes())
                .storageProvider("MEDIA_SERVICE")
                .checksumSha256(details.checksumSha256())
                .type(isVideo ? MediaType.VIDEO : MediaType.IMAGE)
                .visibility(Visibility.PRIVATE)
                .isFavorite(false)
                .uploadedAt(details.uploadedAt() != null ? details.uploadedAt() : now)
                .deletedAt(null)
                .createdAt(details.uploadedAt() != null ? details.uploadedAt() : now)
                .updatedAt(now)
                .build();
    }

    private String deduplicateEntryName(String baseName, Set<String> usedNames) {
        if (usedNames.add(baseName)) {
            return baseName;
        }
        int dotIdx = baseName.lastIndexOf('.');
        String stem = dotIdx > 0 ? baseName.substring(0, dotIdx) : baseName;
        String ext = dotIdx > 0 ? baseName.substring(dotIdx) : "";
        int seq = 1;
        String candidate;
        do {
            candidate = stem + "_" + seq++ + ext;
        } while (!usedNames.add(candidate));
        return candidate;
    }

    private String formatBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        final String[] units = new String[]{"B", "KB", "MB", "GB", "TB"};
        int digitGroups = (int) (Math.log10(bytes) / Math.log10(1024));
        return String.format("%.1f %s", bytes / Math.pow(1024, digitGroups), units[digitGroups]);
    }

    private String sanitizeFileName(String rawName) {
        if (rawName == null || rawName.isBlank()) {
            return "media_file";
        }
        String normalized = rawName.replace('\\', '/');
        String base = normalized.substring(normalized.lastIndexOf('/') + 1)
                .replaceAll("[\\r\\n\\t\\p{Cntrl}\"]", "")
                .trim();
        return base.isBlank() ? "media_file" : base;
    }
}
