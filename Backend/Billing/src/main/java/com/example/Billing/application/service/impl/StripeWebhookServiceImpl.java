package com.example.Billing.application.service.impl;

import com.example.Billing.application.service.interfaces.IStripePaymentService;
import com.example.Billing.application.service.interfaces.IStripeWebhookService;
import com.example.Billing.api.dto.response.WebhookResponse;
import com.example.Billing.infrastructure.persistence.document.WebhookEventDocument;
import com.example.Billing.infrastructure.persistence.repository.WebhookEventRepository;
import com.stripe.exception.SignatureVerificationException;
import com.stripe.model.Event;
import com.stripe.model.EventDataObjectDeserializer;
import com.stripe.model.PaymentIntent;
import com.stripe.model.StripeObject;
import com.stripe.net.Webhook;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

import java.time.Instant;

/**
 * Stripe webhook verification and event routing service with MongoDB-backed
 * idempotent replay protection via {@link WebhookEventRepository}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripeWebhookServiceImpl implements IStripeWebhookService {

    private final IStripePaymentService stripePaymentService;
    private final WebhookEventRepository webhookEventRepository;

    @Value("${stripe.webhook.secret}")
    private String webhookSecret;

    @Value("${webhook.timeout.ms}")
    private long webhookTimeoutMs;

    @Value("${webhook.event.max.age}")
    private long webhookEventMaxAge;

    @Override
    public WebhookResponse processWebhook(String payload, String signature) throws SignatureVerificationException {
        long startTime = System.currentTimeMillis();
        log.info("Stripe webhook received");

        Event event;
        try {
            event = Webhook.constructEvent(payload, signature, webhookSecret);
        } catch (SignatureVerificationException e) {
            log.error("Webhook signature validation failed", e);
            throw e;
        }

        String eventId = event.getId();
        String eventType = event.getType();
        long eventCreatedTime = event.getCreated();
        long currentTime = System.currentTimeMillis() / 1000;
        long delaySeconds = currentTime - eventCreatedTime;
        if (delaySeconds > webhookEventMaxAge) {
            log.warn("Webhook event {} is {}s old (maxAge={}s); verifying idempotency store.",
                    eventId, delaySeconds, webhookEventMaxAge);
        }

        if (eventId != null && !eventId.isBlank()) {
            try {
                webhookEventRepository.save(WebhookEventDocument.builder()
                        .stripeEventId(eventId)
                        .eventType(eventType)
                        .processedAt(Instant.now())
                        .build());
            } catch (DuplicateKeyException ex) {
                long processingTime = System.currentTimeMillis() - startTime;
                log.info("Duplicate Stripe webhook event {} ignored idempotently", eventId);
                return WebhookResponse.builder()
                        .status("ALREADY_PROCESSED")
                        .eventId(eventId)
                        .eventType(eventType)
                        .processingTime_ms(processingTime)
                        .timestamp(Instant.now().toString())
                        .message("Duplicate webhook event already processed")
                        .build();
            }
        }

        log.info("Processing webhook: type={}, eventId={}", eventType, eventId);
        if ("payment_intent.succeeded".equals(eventType)) {
            handlePaymentSucceeded(event);
        } else if ("payment_intent.payment_failed".equals(eventType)) {
            handlePaymentFailed(event);
        } else if ("charge.dispute.created".equals(eventType)) {
            handleDisputeCreated(event);
        } else {
            log.debug("Ignoring unhandled webhook event type: {}", eventType);
        }

        long processingTime = System.currentTimeMillis() - startTime;
        if (processingTime > webhookTimeoutMs) {
            log.warn("Webhook processing exceeded threshold: {}ms > {}ms (event={})",
                    processingTime, webhookTimeoutMs, eventType);
        }

        return WebhookResponse.success(eventId, eventType, processingTime, Instant.now().toString());
    }

    private void handlePaymentSucceeded(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        StripeObject stripeObject = deserializer.getObject().orElse(null);
        if (!(stripeObject instanceof PaymentIntent paymentIntent)) {
            log.warn("payment_intent.succeeded event {} had unexpected payload object", event.getId());
            return;
        }
        stripePaymentService.handlePaymentSuccess(paymentIntent.getId());
    }

    private void handlePaymentFailed(Event event) {
        EventDataObjectDeserializer deserializer = event.getDataObjectDeserializer();
        StripeObject stripeObject = deserializer.getObject().orElse(null);
        if (!(stripeObject instanceof PaymentIntent paymentIntent)) {
            log.warn("payment_intent.payment_failed event {} had unexpected payload object", event.getId());
            return;
        }
        String failureReason = paymentIntent.getLastPaymentError() != null
                ? paymentIntent.getLastPaymentError().getMessage()
                : "Payment failed";
        stripePaymentService.handlePaymentFailed(paymentIntent.getId(), failureReason);
    }

    private void handleDisputeCreated(Event event) {
        log.warn("Stripe charge dispute created for event {} — manual review required", event.getId());
    }
}
