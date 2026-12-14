package com.example.Gallery.application.service.helper;

import com.example.Gallery.api.dto.response.MediaDeleteResponse;
import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.infrastructure.client.dto.MediaServiceUploadResponse;
import com.example.Gallery.infrastructure.mapper.GalleryMediaMapper;
import com.example.Gallery.infrastructure.persistence.document.GalleryMediaDocument;
import com.example.Gallery.infrastructure.persistence.repository.GalleryMediaRepository;
import com.example.Gallery.shared.enums.MediaType;
import com.example.Gallery.shared.enums.Visibility;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Transactional persistence boundary helper for Gallery media operations.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class GalleryPersistenceHelper {

    private final GalleryMediaRepository mediaRepository;
    private final GalleryMediaMapper galleryMediaMapper;

    @Transactional
    public MediaItemResponse persistMediaAndLedger(
            String userId,
            MultipartFile file,
            MediaServiceUploadResponse mediaResponse,
            MediaType type) {
        Instant now = Instant.now();

        Optional<GalleryMediaDocument> existingOpt = mediaRepository.findByIdAndUserId(mediaResponse.id(), userId);
        if (existingOpt.isPresent()) {
            GalleryMediaDocument existing = existingOpt.get();
            if (existing.getDeletedAt() != null) {
                existing.setDeletedAt(null);
                existing.setUpdatedAt(now);
                GalleryMediaDocument restored = mediaRepository.save(existing);
                log.info("Restored soft-deleted gallery metadata on deduplicated upload: {}", restored.getId());
                return galleryMediaMapper.toMediaItemResponse(restored);
            }
            log.info("Deduplicated upload matched existing active gallery metadata: {}", existing.getId());
            return galleryMediaMapper.toMediaItemResponse(existing);
        }

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("filename", file.getOriginalFilename());
        metadata.put("contentType", file.getContentType());

        String resolvedMimeType = file.getContentType();
        if (file.getOriginalFilename() != null && file.getOriginalFilename().toLowerCase().endsWith(".mp4")) {
            resolvedMimeType = "video/mp4";
        }

        GalleryMediaDocument galleryMedia = GalleryMediaDocument.builder()
                .id(mediaResponse.id())
                .userId(userId)
                .ownerUserId(userId)
                .originalFileName(file.getOriginalFilename())
                .mimeType(resolvedMimeType)
                .sizeBytes(file.getSize())
                .storageProvider("MEDIA_SERVICE")
                .checksumSha256(mediaResponse.checksumSha256())
                .type(type)
                .visibility(Visibility.PRIVATE)
                .uploadedAt(now)
                .deletedAt(null)
                .createdAt(now)
                .updatedAt(now)
                .metadata(metadata)
                .build();

        try {
            GalleryMediaDocument savedGalleryMedia = mediaRepository.save(galleryMedia);
            log.info("Gallery metadata saved: {}", savedGalleryMedia.getId());
            return galleryMediaMapper.toMediaItemResponse(savedGalleryMedia);
        } catch (DuplicateKeyException ex) {
            GalleryMediaDocument raced = mediaRepository.findByIdAndUserId(mediaResponse.id(), userId)
                    .orElseThrow(() -> ex);
            if (raced.getDeletedAt() != null) {
                raced.setDeletedAt(null);
                raced.setUpdatedAt(now);
                raced = mediaRepository.save(raced);
            }
            log.info("Recovered concurrent deduplicated gallery metadata: {}", raced.getId());
            return galleryMediaMapper.toMediaItemResponse(raced);
        }
    }

    @Transactional
    public MediaDeleteResponse performLocalMediaDeletion(GalleryMediaDocument media, String mediaId) {
        Instant now = Instant.now();
        media.setDeletedAt(now);
        media.setUpdatedAt(now);
        mediaRepository.save(media);
        log.info("Gallery metadata marked deleted: {}", mediaId);
        return new MediaDeleteResponse("Media deleted successfully", mediaId);
    }
}
