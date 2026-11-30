package com.example.Billing.api.controller;

import com.example.Billing.api.dto.response.analytics.UsageAnalyticsResponse;
import com.example.Billing.api.resolver.CurrentUserId;
import com.example.Billing.application.service.interfaces.IUsageAnalyticsService;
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
@RequestMapping("/api/v1/billing/dashboard/analytics")
@RequiredArgsConstructor
@Tag(name = "Usage Analytics", description = "Storage Trends, Media Type Ratios, and Contributor Attribution")
public class UsageAnalyticsController {

    private final IUsageAnalyticsService analyticsService;

    @GetMapping
    @Operation(summary = "Get detailed usage analytics across 5 sub-tabs")
    public ResponseEntity<UsageAnalyticsResponse> getAnalytics(
            @CurrentUserId String userId,
            @RequestParam(defaultValue = "STORAGE") String tab,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate) {
        return ResponseEntity.ok(analyticsService.getAnalytics(userId, tab, startDate, endDate));
    }

    @GetMapping("/contributors")
    @Operation(summary = "Get paginated storage contributors breakdown")
    public ResponseEntity<Page<UsageAnalyticsResponse.ContributorUsageDTO>> getAnalyticsContributors(
            @CurrentUserId String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @PageableDefault(size = 15) Pageable pageable) {
        return ResponseEntity.ok(analyticsService.getContributors(userId, startDate, endDate, pageable));
    }
}
