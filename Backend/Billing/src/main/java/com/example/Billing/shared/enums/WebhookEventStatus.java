package com.example.Billing.shared.enums;

/**
 * Processing lifecycle state for idempotent Stripe webhook delivery handling.
 */
public enum WebhookEventStatus {
    PROCESSING,
    PROCESSED,
    RETRYABLE_FAILURE,
    IGNORED_STALE
}
