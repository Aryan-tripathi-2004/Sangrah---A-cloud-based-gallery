package com.example.Billing.api.dto.response.dashboard;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Builder
public record BillingDashboardResponse(
        StorageSummaryDTO summary,
        List<TimeTrendPointDTO> trend,
        List<DomainBreakdownItemDTO> storageBreakdown,
        MediaTypeBreakdownDTO mediaTypeBreakdown,
        List<EventBillingItemDTO> eventBreakdown,
        BillingSummaryRailDTO billingRail,
        PreviousCycleDTO previousCycle,
        List<RecentActivityItemDTO> recentActivities
) {
    @Builder
    public record StorageSummaryDTO(
            BigDecimal currentBillAccrued,
            BigDecimal accruedChangePctVsLastCycle,
            BigDecimal projectedBillEOM,
            Long activeStorageBytes,
            Integer activeFileCount,
            BigDecimal dailyStorageCost
    ) {}

    @Builder
    public record TimeTrendPointDTO(
            String date,
            Instant timestamp,
            Long uploadsBytes,
            Long deletionsBytes,
            Long netStorageBytes,
            Long cumulativeActiveStorageBytes,
            BigDecimal estimatedDailyCost
    ) {}

    @Builder
    public record DomainBreakdownItemDTO(
            String domain,
            String displayName,
            Long bytes,
            BigDecimal percentage,
            BigDecimal cost,
            Integer fileCount,
            Long coversBytes,
            BigDecimal coversCost,
            Integer coversCount
    ) {}

    @Builder
    public record MediaTypeBreakdownDTO(
            Long imagesBytes,
            BigDecimal imagesPercentage,
            BigDecimal imagesCost,
            Integer imagesCount,
            Long videosBytes,
            BigDecimal videosPercentage,
            BigDecimal videosCost,
            Integer videosCount
    ) {}

    @Builder
    public record EventBillingItemDTO(
            String eventId,
            String eventName,
            String coverMediaId,
            String visibility,
            Long coversSize,
            BigDecimal coversCost,
            Integer coversCount,
            Long eventImagesSize,
            BigDecimal eventImagesCost,
            Integer eventImagesCount,
            Long eventVideosSize,
            BigDecimal eventVideosCost,
            Integer eventVideosCount,
            BigDecimal totalBill,
            Long totalSize,
            BigDecimal ownerSharePercent,
            BigDecimal collabSharePercent,
            BigDecimal guestSharePercent,
            BigDecimal ownerCost,
            BigDecimal collabCost,
            BigDecimal guestCost,
            List<EventContributorDTO> contributors
    ) {}

    @Builder
    public record EventContributorDTO(
            String userId,
            String displayName,
            String avatarUrl,
            String role,
            Integer fileCount,
            Long storageBytes,
            BigDecimal sharePercent,
            BigDecimal cost
    ) {}

    @Builder
    public record BillingSummaryRailDTO(
            BigDecimal storageRate,
            BigDecimal billableUsageGbDays,
            BigDecimal accruedCharges,
            BigDecimal estimatedEomTotal,
            String currency,
            String currencySymbol
    ) {}

    @Builder
    public record PreviousCycleDTO(
            BigDecimal amount,
            BigDecimal changePct,
            Long storageBytes,
            Integer fileCount,
            String periodLabel
    ) {}

    @Builder
    public record RecentActivityItemDTO(
            String id,
            String action,
            String fileName,
            String mediaType,
            String category,
            String entityName,
            String role,
            Long sizeBytes,
            Instant timestamp,
            String userDisplayName,
            String userAvatarUrl
    ) {}
}
