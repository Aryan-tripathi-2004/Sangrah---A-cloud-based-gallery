package com.example.Gallery.api.dto.response;

import com.example.Gallery.shared.enums.MediaType;
import com.example.Gallery.shared.enums.Visibility;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * Response for a single media item
 */
public record MediaItemResponse(
    String id,
    String originalFileName,
    String mimeType,
    long sizeBytes,
    MediaType type,
    String checksumSha256,
    Map<String, Object> metadata,
    Instant uploadedAt,
    Instant deletedAt,
    Visibility visibilityStatus,
    String description,
    boolean isFavorite,
    List<String> tags
) {
    public MediaItemResponse(
            String id, String originalFileName, String mimeType, long sizeBytes,
            MediaType type, String checksumSha256, Map<String, Object> metadata,
            Instant uploadedAt, Instant deletedAt, Visibility visibilityStatus) {
        this(id, originalFileName, mimeType, sizeBytes, type, checksumSha256,
                metadata, uploadedAt, deletedAt, visibilityStatus, null, false, List.of());
    }
}
