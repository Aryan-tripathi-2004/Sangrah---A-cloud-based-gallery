package com.example.Billing.api.dto.response;

import lombok.Builder;

import java.math.BigDecimal;

@Builder
public record StripeConfigResponse(
    String stripePublishableKey,
    Boolean stripeConfigured,
    String message,
    String currency,
    String currencySymbol,
    BigDecimal storageRatePerGbDay
) {}
