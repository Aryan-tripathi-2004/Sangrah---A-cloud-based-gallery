package com.example.Event.api.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Immutable request payload passed during Recycle Bin restore to reconstruct
 * or reactivate event media metadata if prior soft-delete records are absent.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventMediaRestoreRequest(
        String eventId,
        String uploaderUserId,
        String classificationTag,
        String fileName,
        String mimeType,
        String mediaType
) {}
