package com.example.Billing.application.service.impl;

import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import com.example.Billing.infrastructure.persistence.repository.UserBillingSettingsRepository;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;

/**
 * Centralizes consistent default {@link UserBillingSettingsDocument} initialization using configured properties.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class BillingSettingsInitializerImpl implements IBillingSettingsInitializer {

    private final UserBillingSettingsRepository settingsRepository;
    private final BillingCalculator calculator;

    @Value("${billing.free-tier-bytes:0}")
    private long defaultFreeTierBytes;

    @Value("${billing.storage.limit.bytes:107374182400}")
    private long defaultStorageLimitBytes;

    @Value("${billing.default.cost-alert-threshold:100.0}")
    private double defaultCostAlertThreshold;

    @Override
    public UserBillingSettingsDocument getOrInitialize(String userId) {
        return settingsRepository.findByUserId(userId)
                .orElseGet(() -> createDefaultDocument(userId));
    }

    @Override
    public UserBillingSettingsDocument createDefaultDocument(String userId) {
        log.info("Creating default billing settings for user {}", userId);
        Instant now = Instant.now();
        BigDecimal threshold = BigDecimal.valueOf(defaultCostAlertThreshold);
        UserBillingSettingsDocument doc = UserBillingSettingsDocument.builder()
                .userId(userId)
                .planName("Pay-As-You-Go")
                .planStatus("Active")
                .freeTierBytes(defaultFreeTierBytes)
                .storageRatePerGbDay(calculator.getStorageRatePerGbDay())
                .minBillingDays(1)
                .paymentMethods(new ArrayList<>())
                .storageUsageAlertEnabled(true)
                .storageUsageAlertThresholdPercent(80)
                .estimatedBillAlertEnabled(true)
                .estimatedBillAlertThreshold(threshold)
                .invoiceAlertEnabled(true)
                .emailAlertsEnabled(true)
                .inAppAlertsEnabled(false)
                .emailDeliveryEnabled(true)
                .inAppDeliveryEnabled(true)
                .generationSchedule("MONTHLY")
                .customGenerationDay(1)
                .includeStorageSummary(true)
                .includeDailyUsage(true)
                .includeEventBreakdown(true)
                .includeCostAndTaxes(true)
                .includeContributorBreakdown(false)
                .includeFileCountSummary(false)
                .preferredFormat("PDF")
                .monthlySpendLimitEnabled(false)
                .monthlySpendLimit(threshold)
                .storageLimitEnabled(false)
                .storageLimitBytes(defaultStorageLimitBytes)
                .actionOnLimit("SEND_ALERT")
                .autoDeletionEnabled(false)
                .excludeEventCovers(true)
                .excludeProfilePictures(true)
                .excludePinnedItems(false)
                .autoDeleteOlderThanDays(90)
                .totalPaidAllTime(BigDecimal.ZERO)
                .outstandingBalance(BigDecimal.ZERO)
                .preferences(UserBillingSettingsDocument.BillingPreferences.builder()
                        .autoPayEnabled(true)
                        .invoiceEmail(true)
                        .costAlertThreshold(threshold)
                        .build())
                .createdAt(now)
                .updatedAt(now)
                .build();
        return settingsRepository.save(doc);
    }
}
