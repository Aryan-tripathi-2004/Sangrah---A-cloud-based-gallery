package com.example.Media.api.controller;

import com.example.Media.api.annotation.CurrentUserId;
import com.example.Media.api.dto.response.StorageUsageLedgerResponse;
import com.example.Media.api.dto.response.StorageUsageResponse;
import com.example.Media.application.service.interfaces.IMediaTelemetryService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;

@Validated
@RestController
@RequestMapping("/api/v1/media")
@RequiredArgsConstructor
public class MediaTelemetryController {

    private final IMediaTelemetryService telemetryService;

    @GetMapping("/usage")
    @Operation(summary = "Get storage usage for the caller or authorized user")
    public ResponseEntity<StorageUsageResponse> getStorageUsage(
            @RequestParam(required = false) String userId,
            @CurrentUserId String headerUserId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role) {
        return ResponseEntity.ok(telemetryService.getAuthorizedStorageUsage(userId, headerUserId, role));
    }

    @GetMapping("/ledger")
    @Operation(summary = "Get storage ledger for billing (admin or internal services only)")
    public ResponseEntity<Page<StorageUsageLedgerResponse>> getStorageLedger(
            @RequestParam String userId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @CurrentUserId String headerUserId,
            @RequestHeader(value = "X-User-Role", defaultValue = "USER") String role) {
        return ResponseEntity.ok(telemetryService.getAuthorizedStorageLedger(
                userId, startDate, endDate, page, size, headerUserId, role));
    }
}
