package com.example.Media.application.service.interfaces;

import com.example.Media.api.dto.response.CategorySummaryProjection;
import com.example.Media.api.dto.response.MediaActivityEntryProjection;
import com.example.Media.api.dto.response.MediaTypeSummaryProjection;
import com.example.Media.api.dto.response.StorageUsageLedgerResponse;
import com.example.Media.api.dto.response.StorageUsageResponse;
import org.springframework.data.domain.Page;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Service contract for read-only storage telemetry, aggregations, explorer queries,
 * and audit ledger reporting.
 */
public interface IMediaTelemetryService {

    long getStorageUsageBytes(String userId);

    StorageUsageResponse getStorageUsage(String userId);

    StorageUsageResponse getAuthorizedStorageUsage(String userId, String headerUserId, String role);

    List<StorageUsageLedgerResponse> getStorageLedger(String userId, Instant start, Instant end);

    default List<StorageUsageLedgerResponse> getStorageLedger(String userId, Instant start, Instant end, boolean strictPeriod) {
        return getStorageLedger(userId, start, end);
    }

    Page<StorageUsageLedgerResponse> getStorageLedger(String userId, Instant start, Instant end, int page, int size);

    default Page<StorageUsageLedgerResponse> getStorageLedger(
            String userId, Instant start, Instant end, int page, int size, boolean strictPeriod) {
        return getStorageLedger(userId, start, end, page, size);
    }

    Optional<StorageUsageLedgerResponse> getLedgerItem(String userId, String mediaId);

    StorageUsageLedgerResponse getRequiredLedgerItem(String userId, String mediaId);

    List<StorageUsageLedgerResponse> getAuthorizedStorageLedger(
            String userId, Instant startDate, Instant endDate, String headerUserId, String role);

    Page<StorageUsageLedgerResponse> getAuthorizedStorageLedger(
            String userId, Instant startDate, Instant endDate, int page, int size, String headerUserId, String role);

    Page<StorageUsageLedgerResponse> getLedgerEntriesBetweenDates(Instant startDate, Instant endDate, int page, int size);

    List<CategorySummaryProjection> aggregateCategorySummary(String userId, Instant startDate, Instant endDate);

    default List<CategorySummaryProjection> aggregateCategorySummary(
            String userId, Instant startDate, Instant endDate, boolean strictPeriod) {
        return aggregateCategorySummary(userId, startDate, endDate);
    }

    List<MediaTypeSummaryProjection> aggregateMediaTypeSummary(String userId, Instant startDate, Instant endDate);

    default List<MediaTypeSummaryProjection> aggregateMediaTypeSummary(
            String userId, Instant startDate, Instant endDate, boolean strictPeriod) {
        return aggregateMediaTypeSummary(userId, startDate, endDate);
    }

    Page<StorageUsageLedgerResponse> queryExplorerItems(
            String userId,
            String folder,
            String eventId,
            String search,
            String mediaType,
            String classificationTag,
            List<String> customTags,
            Long minSize,
            Long maxSize,
            Instant startDate,
            Instant endDate,
            int page,
            int size);

    Page<MediaActivityEntryProjection> queryActivityLogs(
            String userId,
            Instant startDate,
            Instant endDate,
            String pill,
            String search,
            String eventId,
            int page,
            int size);
}
