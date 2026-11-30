package com.example.Billing.api.dto.response.analytics;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Builder
public record UsageAnalyticsResponse(
        Long avgStorageBytes,
        Long peakStorageBytes,
        Instant peakStorageDate,
        Long totalUploadsBytes,
        BigDecimal totalUploadsChangePct,
        Long totalDeletionsBytes,
        BigDecimal totalDeletionsChangePct,
        List<AnalyticsTrendPointDTO> trend,
        UsageByMediaTypeDTO mediaTypeUsage,
        List<ContributorUsageDTO> contributors
) {
    @Builder
    public record AnalyticsTrendPointDTO(
            String date,
            Instant timestamp,
            Long activeStorageBytes,
            Long uploadsBytes,
            Long deletionsBytes,
            BigDecimal estimatedCost,
            Integer activeFileCount
    ) {}

    @Builder
    public record UsageByMediaTypeDTO(
            Long videosBytes,
            BigDecimal videosPercentage,
            Long imagesBytes,
            BigDecimal imagesPercentage
    ) {}

    @Builder
    public record ContributorUsageDTO(
            String contributorUserId,
            String contributorName,
            String contributorAvatarUrl,
            String role,
            Integer fileCount,
            Long storageBytes,
            BigDecimal sharePercentage,
            BigDecimal cost
    ) {}
}
