package com.example.Billing.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

@Builder
public record AddPaymentMethodRequest(
        @NotBlank String type, // CARD, UPI
        String brand,          // VISA, MASTERCARD, AMEX, UPI
        String last4Digits,
        String upiId,
        Integer expiryMonth,
        Integer expiryYear,
        Boolean isDefault,
        String stripePaymentMethodId
) {}
