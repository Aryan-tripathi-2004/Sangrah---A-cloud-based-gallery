package com.example.Gallery.infrastructure.client.dto;

/**
 * Typed internal request payload for forwarding an existing Gallery item into an Event.
 */
public record ShareFromGalleryInternalRequest(
        String sourceMediaId,
        String userId,
        String originalFileName,
        String mimeType,
        long sizeBytes
) {
}
