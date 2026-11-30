package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.DomainUsageResponse;

/**
 * Service interface for per-domain billing usage summaries scoped strictly to an authenticated user.
 */
public interface IBillingUsageService {

    /**
     * Get storage usage summary for the Gallery domain for a user.
     */
    DomainUsageResponse getGalleryUsage(String userId);

    /**
     * Get storage usage summary for the Events domain for a user.
     */
    DomainUsageResponse getEventUsage(String userId);
}
