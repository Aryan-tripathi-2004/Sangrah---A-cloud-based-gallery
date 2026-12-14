package com.example.Billing.application.service.impl;

import com.example.Billing.application.service.interfaces.IStripePaymentService;
import com.example.Billing.application.service.interfaces.IStripeWebhookService;
import com.example.Billing.api.dto.response.WebhookResponse;
import com.example.Billing.infrastructure.persistence.document.WebhookEventDocument;
import com.example.Billing.infrastructure.persistence.repository.WebhookEventRepository;
import com.example.Billing.shared.enums.WebhookEventStatus;
import com.example.Billing.shared.exception.BillingProcessingException;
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
import org.springframework.data.mongodb.core.FindAndModifyOptions;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Stripe webhook verification and event routing service with MongoDB-backed
 * leased processing and idempotent replay protection via {@link WebhookEventRepository}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StripeWebhookServiceImpl implements IStripeWebhookService {

    private static final long MIN_CLAIM_LEASE_MS = 30_000L;
    private static final int MAX_ERROR_LENGTH = 500;

    private final IStripePaymentService stripePaymentService;
    private final WebhookEventRepository webhookEventRepository;
    private final MongoTemplate mongoTemplate;

    @Value("${stripe.webhook.secret}")
    private String webhookSecret;

    @Value("${webhook.timeout.ms}")
    private long webhookTimeoutMs;

    @Value("${webhook.event.max.age}")
    private long webhookEventMaxAge;

    private final Map<String, Consumer<Event>> eventHandlers = Map.of(
            "payment_intent.succeeded", this::handlePaymentSucceeded,
            "payment_intent.payment_failed", this::handlePaymentFailed,
            "charge.dispute.created", this::handleDisputeCreated
    );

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
        boolean hasEventId = eventId != null && !eventId.isBlank();
        Long eventCreatedTime = event.getCreated();
        long currentTime = Instant.now().getEpochSecond();
        if (eventCreatedTime != null && webhookEventMaxAge > 0L) {
            long delaySeconds = currentTime - eventCreatedTime;
            if (delaySeconds > webhookEventMaxAge) {
                log.warn("Discarding stale Stripe webhook event {} ({}s old > maxAge={}s)",
                        eventId, delaySeconds, webhookEventMaxAge);
                if (hasEventId) {
                    recordIgnoredStaleEventIfAbsent(eventId, eventType, delaySeconds);
                }
                long processingTime = System.currentTimeMillis() - startTime;
                return WebhookResponse.builder()
                        .status("IGNORED_STALE")
                        .eventId(eventId)
                        .eventType(eventType)
                        .processingTime_ms(processingTime)
                        .timestamp(Instant.now().toString())
                        .message("Webhook event exceeded maximum allowed age and was discarded")
                        .build();
            }
        }

        if (hasEventId && !claimEventForProcessing(eventId, eventType)) {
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

        log.info("Processing webhook: type={}, eventId={}", eventType, eventId);
        try {
            dispatchEvent(event, eventType);
            if (hasEventId) {
                markEventProcessed(eventId);
            }
        } catch (RuntimeException ex) {
            if (hasEventId) {
                markEventRetryableFailure(eventId, ex);
            }
            throw ex;
        } catch (Exception ex) {
            if (hasEventId) {
                markEventRetryableFailure(eventId, ex);
            }
            throw new BillingProcessingException("Failed processing Stripe webhook event " + eventId, ex);
        }

        long processingTime = System.currentTimeMillis() - startTime;
        if (processingTime > webhookTimeoutMs) {
            log.warn("Webhook processing exceeded threshold: {}ms > {}ms (event={})",
                    processingTime, webhookTimeoutMs, eventType);
        }

        return WebhookResponse.success(eventId, eventType, processingTime, Instant.now().toString());
    }

    private void recordIgnoredStaleEventIfAbsent(String eventId, String eventType, long delaySeconds) {
        Instant now = Instant.now();
        try {
            webhookEventRepository.save(WebhookEventDocument.builder()
                    .stripeEventId(eventId)
                    .eventType(eventType)
                    .status(WebhookEventStatus.IGNORED_STALE)
                    .attemptCount(0)
                    .lastError("Discarded stale event age=" + delaySeconds + "s (maxAge=" + webhookEventMaxAge + "s)")
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        } catch (DuplicateKeyException ignored) {
            log.debug("Stale webhook event {} already recorded in idempotency store", eventId);
        }
    }

    /**
     * Atomically claims an event for processing.
     *
     * @return true if this worker claimed the event and must process it, false if already processed
     */
    private boolean claimEventForProcessing(String eventId, String eventType) {
        Instant now = Instant.now();
        Instant leaseExpiresAt = now.plusMillis(Math.max(MIN_CLAIM_LEASE_MS, webhookTimeoutMs * 4L));

        try {
            webhookEventRepository.save(WebhookEventDocument.builder()
                    .stripeEventId(eventId)
                    .eventType(eventType)
                    .status(WebhookEventStatus.PROCESSING)
                    .claimExpiresAt(leaseExpiresAt)
                    .attemptCount(1)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
            return true;
        } catch (DuplicateKeyException ex) {
            Criteria retryableOrStaleClaim = new Criteria().orOperator(
                    Criteria.where("status").is(WebhookEventStatus.RETRYABLE_FAILURE),
                    new Criteria().andOperator(
                            Criteria.where("status").is(WebhookEventStatus.PROCESSING),
                            Criteria.where("claimExpiresAt").lte(now)),
                    new Criteria().andOperator(
                            Criteria.where("status").is(null),
                            Criteria.where("processedAt").is(null)));

            Query takeoverQuery = Query.query(new Criteria().andOperator(
                    Criteria.where("stripeEventId").is(eventId),
                    retryableOrStaleClaim));
            Update takeoverUpdate = new Update()
                    .set("status", WebhookEventStatus.PROCESSING)
                    .set("eventType", eventType)
                    .set("claimExpiresAt", leaseExpiresAt)
                    .set("updatedAt", now)
                    .unset("lastError")
                    .inc("attemptCount", 1);

            WebhookEventDocument claimed = mongoTemplate.findAndModify(
                    takeoverQuery,
                    takeoverUpdate,
                    FindAndModifyOptions.options().returnNew(true),
                    WebhookEventDocument.class);
            if (claimed != null) {
                return true;
            }

            WebhookEventDocument existing = webhookEventRepository.findByStripeEventId(eventId).orElse(null);
            if (isTerminal(existing)) {
                return false;
            }
            throw new BillingProcessingException(
                    "Stripe webhook event " + eventId + " is currently being processed by another worker");
        }
    }

    private boolean isTerminal(WebhookEventDocument existing) {
        if (existing == null) {
            return false;
        }
        return existing.getStatus() == WebhookEventStatus.PROCESSED
                || existing.getStatus() == WebhookEventStatus.IGNORED_STALE
                || (existing.getStatus() == null && existing.getProcessedAt() != null);
    }

    private void markEventProcessed(String eventId) {
        Instant now = Instant.now();
        Query query = Query.query(Criteria.where("stripeEventId").is(eventId));
        Update update = new Update()
                .set("status", WebhookEventStatus.PROCESSED)
                .set("processedAt", now)
                .set("updatedAt", now)
                .unset("claimExpiresAt")
                .unset("lastError");
        mongoTemplate.updateFirst(query, update, WebhookEventDocument.class);
    }

    private void markEventRetryableFailure(String eventId, Throwable failure) {
        Query query = Query.query(Criteria.where("stripeEventId").is(eventId)
                .and("status").is(WebhookEventStatus.PROCESSING));
        Update update = new Update()
                .set("status", WebhookEventStatus.RETRYABLE_FAILURE)
                .set("lastError", truncateError(failure != null ? failure.getMessage() : null))
                .set("updatedAt", Instant.now())
                .unset("claimExpiresAt");
        mongoTemplate.updateFirst(query, update, WebhookEventDocument.class);
    }

    private String truncateError(String message) {
        if (message == null || message.isBlank()) {
            return "Webhook handler failed";
        }
        return message.length() <= MAX_ERROR_LENGTH
                ? message
                : message.substring(0, MAX_ERROR_LENGTH);
    }

    private void dispatchEvent(Event event, String eventType) {
        Consumer<Event> handler = eventHandlers.get(eventType);
        if (handler != null) {
            handler.accept(event);
        } else {
            log.debug("Ignoring unhandled webhook event type: {}", eventType);
        }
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
