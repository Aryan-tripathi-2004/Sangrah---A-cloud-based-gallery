package com.example.Event.api.dto.response;

import java.time.Instant;

public record EventActivityLogResponse(
        String id,
        String eventId,
        String eventTitle,
        String ownerUserId,
        String actorUserId,
        String actorName,
        String actorAvatarUrl,
        String actorRole,
        String actionType,
        String details,
        String mediaId,
        String fileName,
        String mediaType,
        Long sizeBytes,
        Long signedSizeDeltaBytes,
        Instant timestamp
) {}
