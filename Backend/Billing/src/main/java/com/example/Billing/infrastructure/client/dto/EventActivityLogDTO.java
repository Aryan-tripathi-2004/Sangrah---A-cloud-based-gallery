package com.example.Billing.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Builder;

import java.time.Instant;

@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventActivityLogDTO(
        String id,
        String eventId,
        String eventTitle,
        String ownerUserId,
        String actorUserId,
        String actorName,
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
