package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.analytics.UsageAnalyticsResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

public interface IUsageAnalyticsService {
    UsageAnalyticsResponse getAnalytics(String userId, String tab, Instant startDate, Instant endDate);

    Page<UsageAnalyticsResponse.ContributorUsageDTO> getContributors(
            String userId, Instant startDate, Instant endDate, Pageable pageable);
}
