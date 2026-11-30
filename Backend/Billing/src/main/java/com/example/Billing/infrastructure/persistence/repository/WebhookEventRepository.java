package com.example.Billing.infrastructure.persistence.repository;

import com.example.Billing.infrastructure.persistence.document.WebhookEventDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface WebhookEventRepository extends MongoRepository<WebhookEventDocument, String> {
    boolean existsByStripeEventId(String stripeEventId);
}
