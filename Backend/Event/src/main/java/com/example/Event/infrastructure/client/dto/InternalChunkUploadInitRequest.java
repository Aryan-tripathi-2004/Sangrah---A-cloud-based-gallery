package com.example.Event.infrastructure.client.dto;

/**
 * Typed payload for initializing a chunked upload session in MediaService.
 */
public record InternalChunkUploadInitRequest(
        String userId,
        String domain,
        String entityRefId,
        String entityName,
        String classificationTag,
        String originalFileName,
        String declaredMimeType,
        Long declaredSizeBytes,
        String uploaderUserId,
        String uploaderName,
        String uploaderRole
) {}
