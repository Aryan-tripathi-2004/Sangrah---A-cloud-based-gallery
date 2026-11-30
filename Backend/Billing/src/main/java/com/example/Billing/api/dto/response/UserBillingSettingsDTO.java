package com.example.Billing.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Builder
public record UserBillingSettingsDTO(
        String id,
        String userId,
        String stripeCustomerId,
        BigDecimal totalPaidAllTime,
        BigDecimal outstandingBalance,
        Boolean autoPayEnabled,
        Boolean invoiceEmail,
        BigDecimal costAlertThreshold,
        Instant createdAt,
        Instant updatedAt,

        // Tab 1: Plan & Usage
        String planName,
        String planStatus,
        Long freeTierBytes,
        BigDecimal storageRatePerGbDay,
        Integer minBillingDays,
        String currency,
        String currencySymbol,

        // Tab 2: Payment Methods
        List<SavedPaymentMethodDTO> paymentMethods,

        // Tab 3: Billing Alerts
        Boolean storageUsageAlertEnabled,
        Integer storageUsageAlertThresholdPercent,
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
        String generationSchedule,
        Integer customGenerationDay,
        Boolean includeStorageSummary,
        Boolean includeDailyUsage,
        Boolean includeEventBreakdown,
        Boolean includeCostAndTaxes,
        Boolean includeContributorBreakdown,
        Boolean includeFileCountSummary,
        String preferredFormat,

        // Tab 5: Cost Controls
        Boolean monthlySpendLimitEnabled,
        BigDecimal monthlySpendLimit,
        Boolean storageLimitEnabled,
        Long storageLimitBytes,
        String actionOnLimit,
        Boolean autoDeletionEnabled,
        Boolean excludeEventCovers,
        Boolean excludeProfilePictures,
        Boolean excludePinnedItems,
        Integer autoDeleteOlderThanDays
) {
    @Builder
    public record SavedPaymentMethodDTO(
            String id,
            String stripePaymentMethodId,
            String type,
            String brand,
            String last4Digits,
            String upiId,
            Integer expiryMonth,
            Integer expiryYear,
            Boolean isDefault,
            Instant addedDate
    ) {}
}
