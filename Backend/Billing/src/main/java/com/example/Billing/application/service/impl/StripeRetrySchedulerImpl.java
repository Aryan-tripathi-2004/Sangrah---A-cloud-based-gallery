package com.example.Billing.application.service.impl;

import com.example.Billing.application.service.interfaces.IStripePaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Scheduled job component triggering retries for eligible failed Stripe payments.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StripeRetrySchedulerImpl {

    private final IStripePaymentService stripePaymentService;

    @Scheduled(fixedRateString = "${billing.payment.retry.check-interval-ms:3600000}")
    public void scheduledRetryFailedPayments() {
        log.debug("Triggering scheduled failed-payment retry sweep");
        stripePaymentService.retryFailedPayments();
    }
}
