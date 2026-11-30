package com.example.Gallery.application.service.impl;

import com.example.Gallery.api.dto.response.GalleryMediaListResponse;
import com.example.Gallery.api.dto.response.MediaDeleteResponse;
import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.api.dto.response.QuotaResponse;
import com.example.Gallery.api.dto.response.StorageUsageResponse;
import com.example.Gallery.application.service.helper.GalleryPersistenceHelper;
import com.example.Gallery.application.service.interfaces.IGalleryMediaService;
import com.example.Gallery.infrastructure.client.MediaServiceClient;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.ResourceRegion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRange;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Slf4j
@Service
@RequiredArgsConstructor
public class GalleryMediaServiceImpl implements IGalleryMediaService {

    private final GalleryMediaRepository mediaRepository;
    private final MediaServiceClient mediaServiceClient;
    private final GalleryMediaMapper galleryMediaMapper;
    private final OrphanedMediaLogRepository orphanedMediaLogRepository;
    private final GalleryPersistenceHelper galleryPersistenceHelper;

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
        log.info("📥 Fetching media file {} for user {}", mediaId, userId);

        GalleryMediaDocument media = mediaRepository.findByIdAndUserId(mediaId, userId)
                .orElseThrow(() -> new ResourceNotFoundException("Media not found or access denied"));

        if (media.isDeleted()) {
            throw new DomainValidationException("Media has been deleted");
        }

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

        Resource resource = getMediaFile(userId, mediaId);

        String mime = details.mimeType();
        if (("video/quicktime".equalsIgnoreCase(mime) || mime == null || mime.isBlank())
                && details.originalFileName() != null && details.originalFileName().toLowerCase().endsWith(".mp4")) {
            mime = "video/mp4";
        }
        org.springframework.http.MediaType mediaType;
        try {
            mediaType = org.springframework.http.MediaType.parseMediaType(mime);
        } catch (Exception e) {
            mediaType = org.springframework.http.MediaType.APPLICATION_OCTET_STREAM;
        }

        ContentDisposition contentDisposition = ContentDisposition.inline()
                .filename(sanitizeFileName(details.originalFileName()), StandardCharsets.UTF_8)
                .build();

        long contentLength = resolveContentLength(resource);
        if (rangeHeader != null && !rangeHeader.isBlank() && contentLength > 0) {
            try {
                List<HttpRange> ranges = HttpRange.parseRanges(rangeHeader);
                if (!ranges.isEmpty()) {
                    HttpRange range = ranges.get(0);
                    long start = range.getRangeStart(contentLength);
                    long end = range.getRangeEnd(contentLength);
                    if (start >= contentLength || start > end) {
                        return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                                .header(HttpHeaders.CONTENT_RANGE, "bytes */" + contentLength)
                                .build();
                    }
                    long length = Math.min(2L * 1024L * 1024L, end - start + 1);
                    return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
                            .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
                            .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                            .header("X-Content-Type-Options", "nosniff")
                            .contentType(mediaType)
                            .body(new ResourceRegion(resource, start, length));
                }
            } catch (IllegalArgumentException ex) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + contentLength)
                        .build();
            }
        }

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition.toString())
                .header(HttpHeaders.ACCEPT_RANGES, "bytes")
                .header("X-Content-Type-Options", "nosniff")
                .contentType(mediaType)
                .body(resource);
    }

    @Override
    public MediaDeleteResponse deleteMedia(String userId, String mediaId) {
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

        boolean isVideo = details.mimeType() != null && details.mimeType().toLowerCase().startsWith("video/");
        GalleryMediaDocument restoredDoc = GalleryMediaDocument.builder()
                .id(mediaId)
                .userId(authoritativeUserId)
                .ownerUserId(authoritativeUserId)
                .originalFileName(details.originalFileName() != null ? details.originalFileName() : "restored-media")
                .mimeType(details.mimeType())
                .sizeBytes(details.sizeBytes())
                .storageProvider("MEDIA_SERVICE")
                .checksumSha256(details.checksumSha256())
                .type(isVideo ? MediaType.VIDEO : MediaType.IMAGE)
                .visibility(Visibility.PRIVATE)
                .uploadedAt(details.uploadedAt() != null ? details.uploadedAt() : now)
                .deletedAt(null)
                .createdAt(details.uploadedAt() != null ? details.uploadedAt() : now)
                .updatedAt(now)
                .build();
        mediaRepository.save(restoredDoc);
        log.info("✅ [INTERNAL] Reconstructed and restored GalleryMediaDocument {} for user {}", mediaId, authoritativeUserId);
    }

    @Override
    public GalleryMediaListResponse listUserMedia(String userId) {
        return listUserMedia(userId, 0, 50);
    }

    @Override
    public GalleryMediaListResponse listUserMedia(String userId, int page, int size) {
        log.info("📋 Listing media for user: {} (page: {}, size: {})", userId, page, size);

        int validPage = Math.max(0, page);
        int validSize = Math.min(100, Math.max(1, size));
        Pageable pageable = PageRequest.of(validPage, validSize, Sort.by(Sort.Direction.DESC, "uploadedAt"));
        Page<GalleryMediaDocument> mediaPage = mediaRepository.findByUserIdAndDeletedAtIsNull(userId, pageable);
        log.info("Found {} active files on page {}/{}", mediaPage.getNumberOfElements(), validPage, mediaPage.getTotalPages());

        Page<MediaItemResponse> responsePage = mediaPage.map(galleryMediaMapper::toMediaItemResponse);
        return GalleryMediaListResponse.from(responsePage);
    }

    @Override
    public QuotaResponse getQuota() {
        log.info("?? Fetching quota descriptor");
        return new QuotaResponse("Deprecated: Use /api/v1/gallery/storage-usage instead", 10737418240L, 0L, true, "/api/v1/gallery/storage-usage");
    }

    private String formatBytes(long bytes) {
        if (bytes <= 0) return "0 B";
        final String[] units = new String[]{"B", "KB", "MB", "GB", "TB"};
        int digitGroups = (int) (Math.log10(bytes) / Math.log10(1024));
        return String.format("%.1f %s", bytes / Math.pow(1024, digitGroups), units[digitGroups]);
    }

    private long resolveContentLength(Resource resource) {
        try {
            return resource.contentLength();
        } catch (IOException ex) {
            return -1L;
        }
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
