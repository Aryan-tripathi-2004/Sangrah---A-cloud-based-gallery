package com.example.Billing.api.controller;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.StorageUsageSummaryResponse;
import com.example.Billing.api.resolver.CurrentUserId;
import com.example.Billing.application.service.interfaces.IBillingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/billing")
@RequiredArgsConstructor
@Tag(name = "Storage Usage", description = "APIs for storage usage information")
public class StorageUsageController {

    private final IBillingService billingService;

    @GetMapping("/storage-usage")
    @Operation(summary = "Get storage usage for current user")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<StorageUsageSummaryResponse> getStorageUsage(@CurrentUserId String userId) {
        return ResponseEntity.ok(billingService.getStorageUsageSummary(userId));
    }

    @GetMapping("/storage-usage/details")
    @Operation(summary = "Get detailed storage usage records")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<Page<StorageUsageLedgerDTO>> getStorageUsageDetails(
            @CurrentUserId String userId,
            @PageableDefault(size = 50) Pageable pageable) {
        return ResponseEntity.ok(billingService.getStorageUsageDetails(userId, pageable));
    }
}