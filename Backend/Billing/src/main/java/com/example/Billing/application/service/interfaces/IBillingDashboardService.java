package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;

import java.time.Instant;

public interface IBillingDashboardService {
    BillingDashboardResponse getComprehensiveDashboard(String userId, Instant startDate, Instant endDate);

    Page<BillingDashboardResponse.EventBillingItemDTO> getEventBreakdown(
            String userId, Instant startDate, Instant endDate, String search, Pageable pageable);

    Page<BillingDashboardResponse.EventContributorDTO> getEventContributors(
            String userId, String eventId, Instant startDate, Instant endDate, Pageable pageable);

    byte[] exportCsv(String userId, Instant startDate, Instant endDate);

    ResponseEntity<byte[]> exportCsvResponse(String userId, Instant startDate, Instant endDate);
}
