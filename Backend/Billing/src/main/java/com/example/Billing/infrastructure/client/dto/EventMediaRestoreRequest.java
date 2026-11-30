package com.example.Billing.infrastructure.client.dto;

/**
 * Immutable request payload forwarded to EventService when restoring
 * soft-deleted event media or event cover assets from the Recycle Bin.
 */
public record EventMediaRestoreRequest(
        String eventId,
        String uploaderUserId,
        String classificationTag,
        String fileName,
        String mimeType,
        String mediaType
) {}
