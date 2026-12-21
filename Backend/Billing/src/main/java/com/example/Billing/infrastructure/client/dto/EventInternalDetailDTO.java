package com.example.Billing.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;
import java.util.List;

/**
 * Typed representation of internal event detail responses from EventService.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record EventInternalDetailDTO(
        String id,
        String title,
        String coverImageId,
        String visibility,
        String status,
        Instant createdAt,
        Instant deletedAt,
        Long mediaCount,
        List<String> mediaIds
) {
    public String resolvedTitle() {
        return title != null && !title.isBlank() ? title : "Event " + id;
    }

    public String resolvedVisibility() {
        return visibility != null && !visibility.isBlank() ? visibility : "PUBLIC";
    }

    public String resolvedCoverImageId() {
        return coverImageId != null && !coverImageId.isBlank() ? coverImageId : null;
    }

    public List<String> safeMediaIds() {
        return mediaIds != null ? mediaIds : List.of();
    }
}
