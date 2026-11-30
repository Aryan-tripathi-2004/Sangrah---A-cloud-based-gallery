package com.example.Media.api.dto.response;

/**
 * Aggregated storage metrics for a normalized platform category
 * ({@code GALLERY}, {@code EVENTS}, or {@code PROFILE_PICTURE}).
 */
public record CategorySummaryProjection(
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

    public long safeFileCount() {
        return fileCount != null ? fileCount : 0L;
    }

    public long safeCoversBytes() {
        return coversBytes != null ? coversBytes : 0L;
    }

    public long safeCoversCount() {
        return coversCount != null ? coversCount : 0L;
    }

    public double safeTotalByteDays() {
        return totalByteDays != null ? totalByteDays : 0.0;
    }

    public double safeCoversByteDays() {
        return coversByteDays != null ? coversByteDays : 0.0;
    }
}
