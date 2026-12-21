package com.example.Media.application.service.impl;

import com.example.Media.api.dto.response.CategorySummaryProjection;
import com.example.Media.api.dto.response.MediaActivityEntryProjection;
import com.example.Media.api.dto.response.MediaTypeSummaryProjection;
import com.example.Media.api.dto.response.StorageUsageLedgerResponse;
import com.example.Media.api.dto.response.StorageUsageResponse;
import com.example.Media.application.service.interfaces.IMediaAuthorizationService;
import com.example.Media.application.service.interfaces.IMediaQuotaService;
import com.example.Media.application.service.interfaces.IMediaTelemetryService;
import com.example.Media.infrastructure.mapper.MediaMapper;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.infrastructure.persistence.repository.StorageUsageLedgerRepository;
import com.example.Media.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Database-backed storage telemetry, MongoDB aggregations, explorer queries, and ledger audit reporting.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MediaTelemetryServiceImpl implements IMediaTelemetryService {

    private static final int MAX_LEDGER_PAGE_SIZE = 2000;
    private static final int MAX_BATCH_PAGE_SIZE = 500;
    private static final int MAX_QUERY_PAGE_SIZE = 100;

    private final StorageUsageLedgerRepository ledgerRepository;
    private final MediaMapper mediaMapper;
    private final IMediaAuthorizationService authorizationService;
    private final IMediaQuotaService mediaQuotaService;

    @Value("${media.storage.limit.bytes:107374182400}")
    private long storageLimitBytes;

    @Override
    public long getStorageUsageBytes(String userId) {
        if (userId == null || userId.isBlank()) {
            return 0L;
        }
        Long totalBytes = ledgerRepository.sumActiveSizeBytesByUserId(userId);
        return totalBytes != null ? totalBytes : 0L;
    }

    @Override
    public StorageUsageResponse getStorageUsage(String userId) {
        long usedBytes = getStorageUsageBytes(userId);
        long effectiveLimit = mediaQuotaService.resolveEffectiveDisplayLimitBytes(userId);
        double pct = effectiveLimit > 0 ? (usedBytes * 100.0) / effectiveLimit : 0.0;
        return new StorageUsageResponse(userId, usedBytes, effectiveLimit, pct);
    }

    @Override
    public StorageUsageResponse getAuthorizedStorageUsage(String userId, String headerUserId, String role) {
        String targetUserId = (userId != null && !userId.isBlank()) ? userId : headerUserId;
        if (targetUserId == null || targetUserId.isBlank()) {
            throw new IllegalArgumentException("User ID must be provided");
        }
        authorizationService.verifyCanViewUsage(targetUserId, headerUserId, role);
        return getStorageUsage(targetUserId);
    }

    @Override
    public List<StorageUsageLedgerResponse> getStorageLedger(String userId, Instant start, Instant end) {
        return getStorageLedger(userId, start, end, false);
    }

    @Override
    public List<StorageUsageLedgerResponse> getStorageLedger(String userId, Instant start, Instant end, boolean strictPeriod) {
        return getStorageLedger(userId, start, end, 0, MAX_LEDGER_PAGE_SIZE, strictPeriod).getContent();
    }

    @Override
    public Page<StorageUsageLedgerResponse> getStorageLedger(String userId, Instant startDate, Instant endDate, int page, int size) {
        return getStorageLedger(userId, startDate, endDate, page, size, false);
    }

    @Override
    public Page<StorageUsageLedgerResponse> getStorageLedger(
            String userId, Instant startDate, Instant endDate, int page, int size, boolean strictPeriod) {
        Instant start = startDate != null ? startDate : Instant.EPOCH;
        Instant end = endDate != null ? endDate : Instant.now();
        Pageable pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(MAX_LEDGER_PAGE_SIZE, Math.max(1, size)),
                Sort.by(Sort.Direction.ASC, "id"));
        Page<StorageUsageLedgerDocument> ledgerPage = strictPeriod
                ? ledgerRepository.findPeriodActivityLedgerForUser(userId, start, end, pageable)
                : ledgerRepository.findActiveLedgerInPeriodForUser(userId, start, end, pageable);
        return ledgerPage.map(mediaMapper::toLedgerResponse);
    }

    @Override
    public Optional<StorageUsageLedgerResponse> getLedgerItem(String userId, String mediaId) {
        if (userId == null || userId.isBlank() || mediaId == null || mediaId.isBlank()) {
            return Optional.empty();
        }
        return ledgerRepository.findFirstByDomainRefIdAndUserId(mediaId, userId)
                .map(mediaMapper::toLedgerResponse);
    }

    @Override
    public StorageUsageLedgerResponse getRequiredLedgerItem(String userId, String mediaId) {
        return getLedgerItem(userId, mediaId)
                .orElseThrow(() -> new ResourceNotFoundException("Ledger entry not found for media: " + mediaId));
    }

    @Override
    public List<StorageUsageLedgerResponse> getAuthorizedStorageLedger(
            String userId, Instant startDate, Instant endDate, String headerUserId, String role) {
        authorizationService.verifyCanViewLedger(headerUserId, role);
        return getStorageLedger(userId, startDate, endDate);
    }

    @Override
    public Page<StorageUsageLedgerResponse> getAuthorizedStorageLedger(
            String userId, Instant startDate, Instant endDate, int page, int size, String headerUserId, String role) {
        authorizationService.verifyCanViewLedger(headerUserId, role);
        return getStorageLedger(userId, startDate, endDate, page, size);
    }

    @Override
    public Page<StorageUsageLedgerResponse> getLedgerEntriesBetweenDates(Instant startDate, Instant endDate, int page, int size) {
        Pageable pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(MAX_BATCH_PAGE_SIZE, Math.max(1, size)),
                Sort.by(Sort.Direction.ASC, "id"));
        return ledgerRepository.findActiveLedgerInPeriod(startDate, endDate, pageable)
                .map(mediaMapper::toLedgerResponse);
    }

    @Override
    public List<CategorySummaryProjection> aggregateCategorySummary(String userId, Instant startDate, Instant endDate) {
        return aggregateCategorySummary(userId, startDate, endDate, false);
    }

    @Override
    public List<CategorySummaryProjection> aggregateCategorySummary(
            String userId, Instant startDate, Instant endDate, boolean strictPeriod) {
        Instant effectiveStart = startDate != null ? startDate : Instant.EPOCH;
        Instant effectiveEnd = endDate != null ? endDate : Instant.now();
        Instant now = Instant.now();
        return strictPeriod
                ? ledgerRepository.aggregateCategorySummaryUploadedInPeriod(userId, effectiveStart, effectiveEnd, now)
                : ledgerRepository.aggregateCategorySummary(userId, effectiveStart, effectiveEnd, now);
    }

    @Override
    public List<MediaTypeSummaryProjection> aggregateMediaTypeSummary(String userId, Instant startDate, Instant endDate) {
        return aggregateMediaTypeSummary(userId, startDate, endDate, false);
    }

    @Override
    public List<MediaTypeSummaryProjection> aggregateMediaTypeSummary(
            String userId, Instant startDate, Instant endDate, boolean strictPeriod) {
        Instant effectiveStart = startDate != null ? startDate : Instant.EPOCH;
        Instant effectiveEnd = endDate != null ? endDate : Instant.now();
        Instant now = Instant.now();
        return strictPeriod
                ? ledgerRepository.aggregateMediaTypeSummaryUploadedInPeriod(userId, effectiveStart, effectiveEnd, now)
                : ledgerRepository.aggregateMediaTypeSummary(userId, effectiveStart, effectiveEnd, now);
    }

    @Override
    public Page<StorageUsageLedgerResponse> queryExplorerItems(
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
            int size) {
        Pageable pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(MAX_QUERY_PAGE_SIZE, Math.max(1, size)));
        return ledgerRepository.queryExplorerItems(
                userId, folder, eventId, search, mediaType, classificationTag,
                customTags, minSize, maxSize, startDate, endDate, pageable
        ).map(mediaMapper::toLedgerResponse);
    }

    @Override
    public Page<MediaActivityEntryProjection> queryActivityLogs(
            String userId,
            Instant startDate,
            Instant endDate,
            String pill,
            String search,
            String eventId,
            int page,
            int size) {
        Pageable pageable = PageRequest.of(
                Math.max(0, page),
                Math.min(MAX_QUERY_PAGE_SIZE, Math.max(1, size)));
        return ledgerRepository.queryActivityLogs(userId, startDate, endDate, pill, search, eventId, pageable);
    }
}
