package com.example.Gallery.infrastructure.client.dto;

/**
 * Typed internal request payload for initializing a chunked media upload session.
 */
public record ChunkUploadInitInternalRequest(
        String userId,
        String domain,
        String classificationTag,
        String entityName,
        String originalFileName,
        String declaredMimeType,
        long declaredSizeBytes,
        String uploaderUserId,
        String uploaderRole
) {
}
