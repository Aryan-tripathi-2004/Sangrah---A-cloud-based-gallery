package com.example.Media.api.controller;

import com.example.Media.api.dto.response.CategorySummaryProjection;
import com.example.Media.api.dto.response.MediaActivityEntryProjection;
import com.example.Media.api.dto.response.MediaTypeSummaryProjection;
import com.example.Media.api.dto.response.StorageUsageLedgerResponse;
import com.example.Media.api.dto.response.StorageUsageResponse;
import com.example.Media.application.service.interfaces.IMediaTelemetryService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

@RestController
@RequestMapping("/internal/api/v1/media")
@RequiredArgsConstructor
public class InternalMediaTelemetryController {

    private final IMediaTelemetryService telemetryService;

    @GetMapping("/usage")
    public StorageUsageResponse getStorageUsage(@RequestParam String userId) {
        return telemetryService.getStorageUsage(userId);
    }

    @GetMapping("/ledger/user")
    public Page<StorageUsageLedgerResponse> getUserStorageLedger(
            @RequestParam String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            @RequestParam(defaultValue = "false") boolean strictPeriod) {
        return telemetryService.getStorageLedger(userId, startDate, endDate, page, size, strictPeriod);
    }

    @GetMapping("/ledger/user/all")
    public List<StorageUsageLedgerResponse> getAllUserStorageLedger(
            @RequestParam String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "false") boolean strictPeriod) {
        return telemetryService.getStorageLedger(userId, startDate, endDate, strictPeriod);
    }

    @GetMapping("/ledger/item/{mediaId}")
    public StorageUsageLedgerResponse getLedgerItem(
            @PathVariable String mediaId,
            @RequestParam String userId) {
        return telemetryService.getRequiredLedgerItem(userId, mediaId);
    }

    @GetMapping("/ledger")
    public Page<StorageUsageLedgerResponse> getPaginatedStorageLedger(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "500") int size) {
        return telemetryService.getLedgerEntriesBetweenDates(startDate, endDate, page, size);
    }

    @GetMapping("/telemetry/categories")
    public List<CategorySummaryProjection> aggregateCategories(
            @RequestParam String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "false") boolean strictPeriod) {
        return telemetryService.aggregateCategorySummary(userId, startDate, endDate, strictPeriod);
    }

    @GetMapping("/telemetry/media-types")
    public List<MediaTypeSummaryProjection> aggregateMediaTypes(
            @RequestParam String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "false") boolean strictPeriod) {
        return telemetryService.aggregateMediaTypeSummary(userId, startDate, endDate, strictPeriod);
    }

    @GetMapping("/telemetry/explorer")
    public Page<StorageUsageLedgerResponse> queryExplorer(
            @RequestParam String userId,
            @RequestParam(defaultValue = "ALL") String folder,
            @RequestParam(required = false) String eventId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String mediaType,
            @RequestParam(required = false) String classificationTag,
            @RequestParam(required = false) List<String> customTags,
            @RequestParam(required = false) Long minSize,
            @RequestParam(required = false) Long maxSize,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return telemetryService.queryExplorerItems(
                userId, folder, eventId, search, mediaType, classificationTag,
                customTags, minSize, maxSize, startDate, endDate, page, size);
    }

    @GetMapping("/telemetry/activity")
    public Page<MediaActivityEntryProjection> queryActivity(
            @RequestParam String userId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "ALL") String pill,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String eventId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return telemetryService.queryActivityLogs(userId, startDate, endDate, pill, search, eventId, page, size);
    }
}
