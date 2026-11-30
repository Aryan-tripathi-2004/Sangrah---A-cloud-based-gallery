package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.UserBillingSettingsDTO;
import com.example.Billing.application.service.interfaces.IBillingSettingsInitializer;
import com.example.Billing.application.service.interfaces.IStripeGateway;
import com.example.Billing.application.service.interfaces.IStripeIntegrationService;
import com.example.Billing.infrastructure.mapper.UserBillingSettingsMapper;
import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Provides Stripe configuration status and delegates user billing settings initialization
 * to {@link IBillingSettingsInitializer}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripeIntegrationServiceImpl implements IStripeIntegrationService {

    private final IBillingSettingsInitializer settingsInitializer;
    private final UserBillingSettingsMapper userBillingSettingsMapper;
    private final BillingCalculator billingCalculator;
    private final IStripeGateway stripeGateway;

    @Override
    public UserBillingSettingsDTO getUserSettings(String userId) {
        UserBillingSettingsDocument doc = settingsInitializer.getOrInitialize(userId);
        return userBillingSettingsMapper.toDTO(doc, billingCalculator);
    }

    @Override
    public UserBillingSettingsDTO createDefaultUserSettings(String userId) {
        UserBillingSettingsDocument doc = settingsInitializer.createDefaultDocument(userId);
        return userBillingSettingsMapper.toDTO(doc, billingCalculator);
    }

    @Override
    public com.example.Billing.api.dto.response.StripeConfigResponse getStripeConfig() {
        return com.example.Billing.api.dto.response.StripeConfigResponse.builder()
                .stripePublishableKey(stripeGateway.getPublishableKey())
                .stripeConfigured(stripeGateway.isConfigured())
                .currency(billingCalculator.getCurrency())
                .currencySymbol(billingCalculator.getCurrencySymbol())
                .storageRatePerGbDay(billingCalculator.getStorageRatePerGbDay())
                .build();
    }
}
