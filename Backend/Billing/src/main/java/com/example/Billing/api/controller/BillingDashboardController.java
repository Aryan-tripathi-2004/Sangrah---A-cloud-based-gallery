package com.example.Billing.api.controller;

import com.example.Billing.api.dto.response.CostEstimateDTO;
import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;
import com.example.Billing.api.resolver.CurrentUserId;
import com.example.Billing.application.service.interfaces.IBillingDashboardService;
import com.example.Billing.application.service.interfaces.ICostEstimationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@RestController
@RequestMapping("/api/v1/billing/dashboard")
@RequiredArgsConstructor
@Tag(name = "Billing Dashboard", description = "Comprehensive Overview, Event Cost Breakdown, and CSV Export")
public class BillingDashboardController {

    private final IBillingDashboardService dashboardService;
    private final ICostEstimationService costEstimationService;

    @GetMapping
    @Operation(summary = "Get basic dashboard metrics", description = "Get cost estimate for billing")
    public ResponseEntity<CostEstimateDTO> getDashboard(@CurrentUserId String userId) {
        return ResponseEntity.ok(costEstimationService.estimateCurrentMonthCost(userId));
    }

    @GetMapping("/comprehensive")
    @Operation(summary = "Get comprehensive billing overview dashboard")
    public ResponseEntity<BillingDashboardResponse> getComprehensiveDashboard(
            @CurrentUserId String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate) {
        return ResponseEntity.ok(dashboardService.getComprehensiveDashboard(userId, startDate, endDate));
    }

    @GetMapping("/events")
    @Operation(summary = "Get paginated event storage & cost breakdown")
    public ResponseEntity<Page<BillingDashboardResponse.EventBillingItemDTO>> getEventBreakdown(
            @CurrentUserId String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(required = false) String search,
            @PageableDefault(size = 15) Pageable pageable) {
        return ResponseEntity.ok(dashboardService.getEventBreakdown(userId, startDate, endDate, search, pageable));
    }

    @GetMapping("/events/{eventId}/contributors")
    @Operation(summary = "Get paginated contributors for a specific event")
    public ResponseEntity<Page<BillingDashboardResponse.EventContributorDTO>> getEventContributors(
            @CurrentUserId String userId,
            @PathVariable String eventId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @PageableDefault(size = 15) Pageable pageable) {
        return ResponseEntity.ok(dashboardService.getEventContributors(userId, eventId, startDate, endDate, pageable));
    }

    @GetMapping("/export/csv")
    @Operation(summary = "Export storage usage data as CSV")
    public ResponseEntity<byte[]> exportCsv(
            @CurrentUserId String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate) {
        return dashboardService.exportCsvResponse(userId, startDate, endDate);
    }
}
