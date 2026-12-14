package com.example.Billing.application.service.interfaces;

import com.stripe.exception.StripeException;
import com.stripe.model.PaymentIntent;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Infrastructure adapter isolating direct Stripe SDK API invocations.
 */
public interface IStripeGateway {

    String getCurrency();

    String getPublishableKey();

    boolean isConfigured();

    String createCustomer(String userId, String email) throws StripeException;

    PaymentIntent createPaymentIntent(
            BigDecimal amount,
            String customerId,
            String invoiceId,
            Map<String, String> metadata
    ) throws StripeException;

    PaymentIntent createOffSessionPaymentIntent(
            BigDecimal amount,
            String customerId,
            String paymentMethodId,
            String invoiceId,
            Map<String, String> metadata
    ) throws StripeException;

    PaymentIntent retrievePaymentIntent(String paymentIntentId) throws StripeException;
}
