package com.example.Billing.application.service.interfaces;

import com.example.Billing.infrastructure.persistence.document.UserBillingSettingsDocument;

/**
 * Single source of truth for retrieving or lazily initializing consistent default billing settings.
 */
public interface IBillingSettingsInitializer {

    UserBillingSettingsDocument getOrInitialize(String userId);

    UserBillingSettingsDocument createDefaultDocument(String userId);
}
