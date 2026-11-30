package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.DomainUsageResponse;
import com.example.Billing.application.service.interfaces.IBillingCycleResolver;
import com.example.Billing.application.service.interfaces.IBillingUsageService;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.dto.CategorySummaryDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Provides user-scoped per-domain storage usage summaries backed by MediaService telemetry pipelines.
 */
@Service
@RequiredArgsConstructor
public class BillingUsageServiceImpl implements IBillingUsageService {

    private static final double SECONDS_PER_DAY = 86_400.0;

    private final MediaServiceClient mediaServiceClient;
    private final IBillingCycleResolver billingCycleResolver;

    @Override
    public DomainUsageResponse getGalleryUsage(String userId) {
        return getUsageForCategory(userId, "GALLERY");
    }

    @Override
    public DomainUsageResponse getEventUsage(String userId) {
        return getUsageForCategory(userId, "EVENTS");
    }

    private DomainUsageResponse getUsageForCategory(String userId, String categoryKey) {
        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(null, null);
        List<CategorySummaryDTO> summaries = mediaServiceClient.aggregateCategories(
                userId, period.startDate(), period.effectiveEndDate());
        double byteDays = summaries == null ? 0.0 : summaries.stream()
                .filter(s -> categoryKey.equalsIgnoreCase(s.category()))
                .mapToDouble(CategorySummaryDTO::safeTotalByteDays)
                .sum();
        long bytesSeconds = Math.round(byteDays * SECONDS_PER_DAY);
        return new DomainUsageResponse(categoryKey, bytesSeconds);
    }
}
