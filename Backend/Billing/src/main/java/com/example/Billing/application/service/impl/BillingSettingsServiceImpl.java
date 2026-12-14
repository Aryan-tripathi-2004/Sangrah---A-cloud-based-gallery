package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.request.AddPaymentMethodRequest;
import com.example.Billing.api.dto.request.UpdateBillingSettingsRequest;
import com.example.Billing.api.dto.response.UserBillingSettingsDTO;
import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.application.service.interfaces.IBillingSettingsService;
import com.example.Billing.infrastructure.mapper.UserBillingSettingsMapper;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import com.example.Billing.infrastructure.persistence.repository.UserBillingSettingsRepository;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class BillingSettingsServiceImpl implements IBillingSettingsService {

    private final UserBillingSettingsRepository settingsRepository;
    private final IBillingSettingsInitializer settingsInitializer;
    private final UserBillingSettingsMapper mapper;
    private final BillingCalculator calculator;

    @Override
    public UserBillingSettingsDTO getSettings(String userId) {
        UserBillingSettingsDocument doc = settingsInitializer.getOrInitialize(userId);
        return mapper.toDTO(doc, calculator);
    }

    @Override
    public UserBillingSettingsDTO updateSettings(String userId, UpdateBillingSettingsRequest request) {
        log.info("Updating billing settings for user: {}", userId);
        UserBillingSettingsDocument doc = settingsInitializer.getOrInitialize(userId);

        // Tab 3: Alerts
        if (request.storageUsageAlertEnabled() != null) doc.setStorageUsageAlertEnabled(request.storageUsageAlertEnabled());
        if (request.storageUsageAlertThresholdPercent() != null) doc.setStorageUsageAlertThresholdPercent(request.storageUsageAlertThresholdPercent());
        if (request.estimatedBillAlertEnabled() != null) doc.setEstimatedBillAlertEnabled(request.estimatedBillAlertEnabled());
        if (request.estimatedBillAlertThreshold() != null) doc.setEstimatedBillAlertThreshold(request.estimatedBillAlertThreshold());
        if (request.invoiceAlertEnabled() != null) doc.setInvoiceAlertEnabled(request.invoiceAlertEnabled());
        if (request.emailAlertsEnabled() != null) doc.setEmailAlertsEnabled(request.emailAlertsEnabled());
        if (request.inAppAlertsEnabled() != null) doc.setInAppAlertsEnabled(request.inAppAlertsEnabled());
        if (request.alertEmail() != null) doc.setAlertEmail(request.alertEmail());

        // Tab 4: Invoices
        if (request.emailDeliveryEnabled() != null) doc.setEmailDeliveryEnabled(request.emailDeliveryEnabled());
        if (request.inAppDeliveryEnabled() != null) doc.setInAppDeliveryEnabled(request.inAppDeliveryEnabled());
        if (request.deliveryEmail() != null) doc.setDeliveryEmail(request.deliveryEmail());
        if (request.generationSchedule() != null) doc.setGenerationSchedule(request.generationSchedule());
        if (request.customGenerationDay() != null) doc.setCustomGenerationDay(request.customGenerationDay());
        if (request.includeStorageSummary() != null) doc.setIncludeStorageSummary(request.includeStorageSummary());
        if (request.includeDailyUsage() != null) doc.setIncludeDailyUsage(request.includeDailyUsage());
        if (request.includeEventBreakdown() != null) doc.setIncludeEventBreakdown(request.includeEventBreakdown());
        if (request.includeCostAndTaxes() != null) doc.setIncludeCostAndTaxes(request.includeCostAndTaxes());
        if (request.includeContributorBreakdown() != null) doc.setIncludeContributorBreakdown(request.includeContributorBreakdown());
        if (request.includeFileCountSummary() != null) doc.setIncludeFileCountSummary(request.includeFileCountSummary());
        if (request.preferredFormat() != null) doc.setPreferredFormat(request.preferredFormat());

        // Tab 5: Cost Controls (autoDeletionEnabled defaults to false)
        if (request.monthlySpendLimitEnabled() != null) doc.setMonthlySpendLimitEnabled(request.monthlySpendLimitEnabled());
        if (request.monthlySpendLimit() != null) {
            if (request.monthlySpendLimit().signum() <= 0) {
                throw new IllegalArgumentException("Monthly spend limit must be greater than zero");
            }
            doc.setMonthlySpendLimit(request.monthlySpendLimit());
        }
        if (request.storageLimitEnabled() != null) doc.setStorageLimitEnabled(request.storageLimitEnabled());
        if (request.storageLimitBytes() != null) {
            if (request.storageLimitBytes() <= 0) {
                throw new IllegalArgumentException("Storage guardrail limit must be greater than zero");
            }
            doc.setStorageLimitBytes(request.storageLimitBytes());
        }
        if (request.actionOnLimit() != null) doc.setActionOnLimit(request.actionOnLimit());
        if (request.autoDeletionEnabled() != null) doc.setAutoDeletionEnabled(request.autoDeletionEnabled());
        if (request.excludeEventCovers() != null) doc.setExcludeEventCovers(request.excludeEventCovers());
        if (request.excludeProfilePictures() != null) doc.setExcludeProfilePictures(request.excludeProfilePictures());
        if (request.excludePinnedItems() != null) doc.setExcludePinnedItems(request.excludePinnedItems());
        if (request.autoDeleteOlderThanDays() != null) doc.setAutoDeleteOlderThanDays(request.autoDeleteOlderThanDays());

        doc.setUpdatedAt(Instant.now());
        UserBillingSettingsDocument saved = settingsRepository.save(doc);
        return mapper.toDTO(saved, calculator);
    }

    @Override
    public UserBillingSettingsDTO addPaymentMethod(String userId, AddPaymentMethodRequest request) {
        log.info("Adding payment method for user: {}", userId);
        UserBillingSettingsDocument doc = settingsInitializer.getOrInitialize(userId);

        if (doc.getPaymentMethods() == null) {
            doc.setPaymentMethods(new ArrayList<>());
        }

        boolean isFirst = doc.getPaymentMethods().isEmpty();
        boolean isDefault = Boolean.TRUE.equals(request.isDefault()) || isFirst;

        if (isDefault) {
            for (UserBillingSettingsDocument.SavedPaymentMethod m : doc.getPaymentMethods()) {
                m.setIsDefault(false);
            }
        }

        UserBillingSettingsDocument.SavedPaymentMethod method = UserBillingSettingsDocument.SavedPaymentMethod.builder()
                .id(UUID.randomUUID().toString())
                .stripePaymentMethodId(request.stripePaymentMethodId())
                .type(request.type() != null ? request.type().toUpperCase() : "CARD")
                .brand(request.brand() != null ? request.brand().toUpperCase() : "VISA")
                .last4Digits(request.last4Digits())
                .upiId(request.upiId())
                .expiryMonth(request.expiryMonth())
                .expiryYear(request.expiryYear())
                .isDefault(isDefault)
                .addedDate(Instant.now())
                .build();

        doc.getPaymentMethods().add(method);
        doc.setUpdatedAt(Instant.now());
        UserBillingSettingsDocument saved = settingsRepository.save(doc);
        return mapper.toDTO(saved, calculator);
    }

    @Override
    public UserBillingSettingsDTO deletePaymentMethod(String userId, String paymentMethodId) {
        log.info("Removing payment method {} for user: {}", paymentMethodId, userId);
        UserBillingSettingsDocument doc = settingsInitializer.getOrInitialize(userId);

        if (doc.getPaymentMethods() != null) {
            doc.getPaymentMethods().removeIf(m -> paymentMethodId.equals(m.getId()) || paymentMethodId.equals(m.getStripePaymentMethodId()));
            if (!doc.getPaymentMethods().isEmpty() && doc.getPaymentMethods().stream().noneMatch(m -> Boolean.TRUE.equals(m.getIsDefault()))) {
                doc.getPaymentMethods().get(0).setIsDefault(true);
            }
        }

        doc.setUpdatedAt(Instant.now());
        UserBillingSettingsDocument saved = settingsRepository.save(doc);
        return mapper.toDTO(saved, calculator);
    }

    @Override
    public UserBillingSettingsDTO setDefaultPaymentMethod(String userId, String paymentMethodId) {
        log.info("Setting default payment method {} for user: {}", paymentMethodId, userId);
        UserBillingSettingsDocument doc = settingsInitializer.getOrInitialize(userId);

        if (doc.getPaymentMethods() != null) {
            for (UserBillingSettingsDocument.SavedPaymentMethod m : doc.getPaymentMethods()) {
                m.setIsDefault(paymentMethodId.equals(m.getId()) || paymentMethodId.equals(m.getStripePaymentMethodId()));
            }
        }

        doc.setUpdatedAt(Instant.now());
        UserBillingSettingsDocument saved = settingsRepository.save(doc);
        return mapper.toDTO(saved, calculator);
    }
}
