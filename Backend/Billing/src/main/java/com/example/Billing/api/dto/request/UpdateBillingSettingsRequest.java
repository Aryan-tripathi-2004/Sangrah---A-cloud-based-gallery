package com.example.Billing.api.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record UpdateBillingSettingsRequest(
        // Tab 3: Billing Alerts
        Boolean storageUsageAlertEnabled,
        @Min(1) @Max(100) Integer storageUsageAlertThresholdPercent,
        Boolean estimatedBillAlertEnabled,
        BigDecimal estimatedBillAlertThreshold,
        Boolean invoiceAlertEnabled,
        Boolean emailAlertsEnabled,
        Boolean inAppAlertsEnabled,
        String alertEmail,

        // Tab 4: Invoice Preferences
        Boolean emailDeliveryEnabled,
        Boolean inAppDeliveryEnabled,
        String deliveryEmail,
        String generationSchedule, // MONTHLY, CUSTOM_DAY
        @Min(1) @Max(31) Integer customGenerationDay,
        Boolean includeStorageSummary,
        Boolean includeDailyUsage,
        Boolean includeEventBreakdown,
        Boolean includeCostAndTaxes,
        Boolean includeContributorBreakdown,
        Boolean includeFileCountSummary,
        String preferredFormat, // PDF, CSV

        // Tab 5: Cost Controls
        Boolean monthlySpendLimitEnabled,
        BigDecimal monthlySpendLimit,
        Boolean storageLimitEnabled,
        Long storageLimitBytes,
        String actionOnLimit, // SEND_ALERT, BLOCK_UPLOADS
        Boolean autoDeletionEnabled, // Defaults to false
        Boolean excludeEventCovers,
        Boolean excludeProfilePictures,
        Boolean excludePinnedItems,
        Integer autoDeleteOlderThanDays
) {}
