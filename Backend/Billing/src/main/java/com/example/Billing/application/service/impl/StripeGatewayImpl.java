package com.example.Billing.application.service.impl;

import com.example.Billing.application.service.interfaces.IStripeGateway;
import com.stripe.Stripe;
import com.stripe.exception.StripeException;
import com.stripe.model.Customer;
import com.stripe.model.PaymentIntent;
import com.stripe.param.CustomerCreateParams;
import com.stripe.param.PaymentIntentCreateParams;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;
import java.util.Map;

/**
 * Encapsulates Stripe SDK client initialization, customer registration, and PaymentIntent operations.
 */
@Slf4j
@Service
public class StripeGatewayImpl implements IStripeGateway {

    @Value("${stripe.api.key:}")
    private String stripeApiKey;

    @Value("${stripe.publishable.key:}")
    private String stripePublishableKey;

    @Value("${billing.currency:INR}")
    private String billingCurrency;

    @Value("${billing.customer.default.country:IN}")
    private String defaultCustomerCountry;

    @Value("${billing.customer.default.postal-code:000000}")
    private String defaultCustomerPostalCode;

    @PostConstruct
    public void init() {
        if (isConfigured()) {
            Stripe.apiKey = stripeApiKey;
            log.info("Stripe API initialized");
        } else {
            log.warn("Stripe API key not configured. Payment processing disabled.");
        }
    }

    @Override
    public String getCurrency() {
        return (billingCurrency == null || billingCurrency.isBlank())
                ? "inr"
                : billingCurrency.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    public String getPublishableKey() {
        return stripePublishableKey;
    }

    @Override
    public boolean isConfigured() {
        return stripeApiKey != null && !stripeApiKey.isBlank();
    }

    @Override
    public String createCustomer(String userId, String email) throws StripeException {
        CustomerCreateParams params = CustomerCreateParams.builder()
                .setEmail(email != null && !email.isBlank() ? email : userId + "@sangrah.local")
                .setName("Sangrah User")
                .setAddress(CustomerCreateParams.Address.builder()
                        .setCountry(defaultCustomerCountry)
                        .setPostalCode(defaultCustomerPostalCode)
                        .build())
                .setMetadata(Map.of("userId", userId))
                .build();
        Customer customer = Customer.create(params);
        log.info("Stripe customer created for user {}: {}", userId, customer.getId());
        return customer.getId();
    }

    @Override
    public PaymentIntent createPaymentIntent(
            BigDecimal amount,
            String customerId,
            String invoiceId,
            Map<String, String> metadata) throws StripeException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Payment amount must be positive for Stripe PaymentIntent");
        }
        long smallestUnitAmount = amount.multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        PaymentIntentCreateParams.Builder builder = PaymentIntentCreateParams.builder()
                .setAmount(smallestUnitAmount)
                .setCurrency(getCurrency())
                .setCustomer(customerId)
                .setDescription("Invoice " + invoiceId)
                .setAutomaticPaymentMethods(
                        PaymentIntentCreateParams.AutomaticPaymentMethods.builder()
                                .setEnabled(true)
                                .build());

        if (metadata != null) {
            builder.putAllMetadata(metadata);
        }
        return PaymentIntent.create(builder.build());
    }

    @Override
    public PaymentIntent createOffSessionPaymentIntent(
            BigDecimal amount,
            String customerId,
            String paymentMethodId,
            String invoiceId,
            Map<String, String> metadata) throws StripeException {
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Payment amount must be positive for Stripe PaymentIntent");
        }
        long smallestUnitAmount = amount.multiply(BigDecimal.valueOf(100))
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();

        PaymentIntentCreateParams.Builder builder = PaymentIntentCreateParams.builder()
                .setAmount(smallestUnitAmount)
                .setCurrency(getCurrency())
                .setCustomer(customerId)
                .setPaymentMethod(paymentMethodId)
                .setOffSession(true)
                .setConfirm(true)
                .setDescription("Auto-retry Invoice " + invoiceId);

        if (metadata != null) {
            builder.putAllMetadata(metadata);
        }
        return PaymentIntent.create(builder.build());
    }

    @Override
    public PaymentIntent retrievePaymentIntent(String paymentIntentId) throws StripeException {
        return PaymentIntent.retrieve(paymentIntentId);
    }
}
