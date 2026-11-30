package com.example.Billing.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Aggregated category summary projection returned by MediaService MongoDB pipelines.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record CategorySummaryDTO(
        String category,
        Long totalBytes,
        Long fileCount,
        Long coversBytes,
        Long coversCount,
        Double totalByteDays,
        Double coversByteDays
) {
    public long safeTotalBytes() {
        return totalBytes != null ? totalBytes : 0L;
    }

    public int safeFileCount() {
        return fileCount != null ? fileCount.intValue() : 0;
    }

    public long safeCoversBytes() {
        return coversBytes != null ? coversBytes : 0L;
    }

    public int safeCoversCount() {
        return coversCount != null ? coversCount.intValue() : 0;
    }

    public double safeTotalByteDays() {
        return totalByteDays != null ? totalByteDays : 0.0;
    }

    public double safeCoversByteDays() {
        return coversByteDays != null ? coversByteDays : 0.0;
    }
}
