package com.example.Billing.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Aggregated media-type summary projection returned by MediaService MongoDB pipelines.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MediaTypeSummaryDTO(
        String mediaType,
        Long totalBytes,
        Long fileCount,
        Double totalByteDays
) {
    public long safeTotalBytes() {
        return totalBytes != null ? totalBytes : 0L;
    }

    public int safeFileCount() {
        return fileCount != null ? fileCount.intValue() : 0;
    }

    public double safeTotalByteDays() {
        return totalByteDays != null ? totalByteDays : 0.0;
    }
}
