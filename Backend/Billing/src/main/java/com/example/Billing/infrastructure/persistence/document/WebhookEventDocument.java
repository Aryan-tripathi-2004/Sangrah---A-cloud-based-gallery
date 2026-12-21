package com.example.Billing.infrastructure.persistence.document;

import com.example.Billing.shared.enums.WebhookEventStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Records processed Stripe webhook event IDs to guarantee idempotent replay protection.
 */
@Document(collection = "stripe_webhook_events")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebhookEventDocument {

    @Id
    private String id;

    @Indexed(unique = true)
    private String stripeEventId;

    private String eventType;

    private WebhookEventStatus status;

    private Instant claimExpiresAt;

    private Integer attemptCount;

    private String lastError;

    @CreatedDate
    private Instant createdAt;

    private Instant updatedAt;

    private Instant processedAt;
}
