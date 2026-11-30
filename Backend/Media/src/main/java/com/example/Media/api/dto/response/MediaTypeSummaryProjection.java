package com.example.Media.api.dto.response;

/**
 * Aggregated storage metrics grouped by media type ({@code IMAGE} or {@code VIDEO}).
 */
public record MediaTypeSummaryProjection(
        String mediaType,
        Long totalBytes,
        Long fileCount,
        Double totalByteDays
) {
    public long safeTotalBytes() {
        return totalBytes != null ? totalBytes : 0L;
    }

    public long safeFileCount() {
        return fileCount != null ? fileCount : 0L;
    }

    public double safeTotalByteDays() {
        return totalByteDays != null ? totalByteDays : 0.0;
    }
}
