package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.analytics.UsageAnalyticsResponse;
import com.example.Billing.application.service.interfaces.IBillingCycleResolver;
import com.example.Billing.application.service.interfaces.IEventCostAggregator;
import com.example.Billing.application.service.interfaces.ITimeTrendCalculator;
import com.example.Billing.application.service.interfaces.IUsageAnalyticsService;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import com.example.Billing.infrastructure.mapper.UsageAnalyticsMapper;
import com.example.Billing.shared.enums.MediaType;
import com.example.Billing.shared.exception.UpstreamServiceException;
import com.example.Billing.shared.util.AsyncCompletionUtils;
import com.example.Billing.shared.util.PaginationUtils;
import com.example.Billing.shared.util.PeriodLedgerFilter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * Provides usage analytics backed by clamped period windows, real previous-period change percentages,
 * shared trend/contributor aggregators, and MapStruct mappers.
 */
@Slf4j
@Service
public class UsageAnalyticsServiceImpl implements IUsageAnalyticsService {

    private final MediaServiceClient mediaServiceClient;
    private final ITimeTrendCalculator timeTrendCalculator;
    private final IEventCostAggregator eventCostAggregator;
    private final UsageAnalyticsMapper analyticsMapper;
    private final IBillingCycleResolver billingCycleResolver;
    private final Executor billingTaskExecutor;

    public UsageAnalyticsServiceImpl(
            MediaServiceClient mediaServiceClient,
            ITimeTrendCalculator timeTrendCalculator,
            IEventCostAggregator eventCostAggregator,
            UsageAnalyticsMapper analyticsMapper,
            IBillingCycleResolver billingCycleResolver,
            @Qualifier("billingTaskExecutor") Executor billingTaskExecutor) {
        this.mediaServiceClient = mediaServiceClient;
        this.timeTrendCalculator = timeTrendCalculator;
        this.eventCostAggregator = eventCostAggregator;
        this.analyticsMapper = analyticsMapper;
        this.billingCycleResolver = billingCycleResolver;
        this.billingTaskExecutor = billingTaskExecutor;
    }

    @Override
    public UsageAnalyticsResponse getAnalytics(String userId, String tab, Instant startDate, Instant endDate) {
        log.info("Generating Usage Analytics | user: {} | tab: {} | period: {} to {}", userId, tab, startDate, endDate);

        IBillingCycleResolver.BillingPeriod currentPeriod = billingCycleResolver.resolvePeriod(startDate, endDate);
        IBillingCycleResolver.BillingPeriod previousPeriod = billingCycleResolver.resolvePreviousPeriod(currentPeriod);

        CompletableFuture<List<StorageUsageLedgerDTO>> currentFuture = CompletableFuture.supplyAsync(
                () -> fetchUserLedger(userId, currentPeriod.startDate(), currentPeriod.effectiveEndDate()),
                billingTaskExecutor);
        CompletableFuture<List<StorageUsageLedgerDTO>> previousFuture = CompletableFuture.supplyAsync(
                () -> fetchPreviousLedgerSafely(userId, previousPeriod.startDate(), previousPeriod.effectiveEndDate()),
                billingTaskExecutor);

        List<StorageUsageLedgerDTO> userLedgers = AsyncCompletionUtils.joinUnchecked(currentFuture);
        List<StorageUsageLedgerDTO> previousLedgers = AsyncCompletionUtils.joinUnchecked(previousFuture);

        FlowTotals currentFlow = computeUploadDeleteTotals(
                userLedgers, currentPeriod.startDate(), currentPeriod.effectiveEndDate());
        FlowTotals previousFlow = computeUploadDeleteTotals(
                previousLedgers, previousPeriod.startDate(), previousPeriod.effectiveEndDate());

        long totalVideosBytes = 0L;
        long totalImagesBytes = 0L;
        for (StorageUsageLedgerDTO doc : userLedgers) {
            long size = doc.sizeBytes() != null ? doc.sizeBytes() : 0L;
            if (PeriodLedgerFilter.isActiveAsOfPeriodEnd(doc, currentPeriod.startDate(), currentPeriod.effectiveEndDate())) {
                if (doc.mediaType() == MediaType.VIDEO) {
                    totalVideosBytes += size;
                } else {
                    totalImagesBytes += size;
                }
            }
        }

        ITimeTrendCalculator.TrendSummary trendSummary = timeTrendCalculator.calculateTrend(
                userLedgers,
                currentPeriod.startDate(),
                currentPeriod.effectiveEndDate(),
                ITimeTrendCalculator.SamplingMode.ANALYTICS_UP_TO_45_BUCKETS);
        List<UsageAnalyticsResponse.AnalyticsTrendPointDTO> trendPoints =
                analyticsMapper.toAnalyticsTrendPointList(trendSummary.points());

        long totalMedia = totalVideosBytes + totalImagesBytes;
        BigDecimal totalMediaBd = BigDecimal.valueOf(totalMedia > 0 ? totalMedia : 1L);
        BigDecimal videoPct = BigDecimal.valueOf(totalVideosBytes)
                .multiply(BigDecimal.valueOf(100))
                .divide(totalMediaBd, 1, RoundingMode.HALF_UP);
        BigDecimal imagePct = BigDecimal.valueOf(totalImagesBytes)
                .multiply(BigDecimal.valueOf(100))
                .divide(totalMediaBd, 1, RoundingMode.HALF_UP);

        UsageAnalyticsResponse.UsageByMediaTypeDTO mediaTypeUsage = analyticsMapper.toUsageByMediaTypeDTO(
                totalVideosBytes, videoPct, totalImagesBytes, imagePct);

        Map<String, UserIntegrationService.UserProfileDTO> requestProfiles = new ConcurrentHashMap<>();
        List<UsageAnalyticsResponse.ContributorUsageDTO> contributorList =
                eventCostAggregator.aggregateGlobalContributors(
                        userLedgers, currentPeriod.startDate(), currentPeriod.effectiveEndDate(), requestProfiles);

        return UsageAnalyticsResponse.builder()
                .avgStorageBytes(trendSummary.avgStorageBytes())
                .peakStorageBytes(trendSummary.peakStorageBytes())
                .peakStorageDate(trendSummary.peakStorageDate())
                .totalUploadsBytes(currentFlow.uploadsBytes())
                .totalUploadsChangePct(calculateChangePercent(currentFlow.uploadsBytes(), previousFlow.uploadsBytes()))
                .totalDeletionsBytes(currentFlow.deletionsBytes())
                .totalDeletionsChangePct(calculateChangePercent(currentFlow.deletionsBytes(), previousFlow.deletionsBytes()))
                .trend(trendPoints)
                .mediaTypeUsage(mediaTypeUsage)
                .contributors(contributorList)
                .build();
    }

    @Override
    public Page<UsageAnalyticsResponse.ContributorUsageDTO> getContributors(
            String userId, Instant startDate, Instant endDate, Pageable pageable) {
        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(startDate, endDate);
        List<StorageUsageLedgerDTO> userLedgers = fetchUserLedger(userId, period.startDate(), period.effectiveEndDate());
        List<UsageAnalyticsResponse.ContributorUsageDTO> contributorList =
                eventCostAggregator.aggregateGlobalContributors(
                        userLedgers, period.startDate(), period.effectiveEndDate(), new ConcurrentHashMap<>());
        return PaginationUtils.toPage(contributorList, pageable, 15, PaginationUtils.MAX_PAGE_SIZE);
    }

    private FlowTotals computeUploadDeleteTotals(List<StorageUsageLedgerDTO> entries, Instant start, Instant end) {
        long uploadsBytes = 0L;
        long deletionsBytes = 0L;
        for (StorageUsageLedgerDTO doc : entries) {
            long size = doc.sizeBytes() != null ? doc.sizeBytes() : 0L;
            if (PeriodLedgerFilter.isUploadedInPeriod(doc, start, end)) {
                uploadsBytes += size;
            }
            if (PeriodLedgerFilter.isWithinPeriod(doc.endAt(), start, end)) {
                deletionsBytes += size;
            }
        }
        return new FlowTotals(uploadsBytes, deletionsBytes);
    }

    private BigDecimal calculateChangePercent(long current, long previous) {
        if (previous <= 0L) {
            return current > 0L ? new BigDecimal("100.0") : BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(current - previous)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(previous), 1, RoundingMode.HALF_UP);
    }

    private List<StorageUsageLedgerDTO> fetchUserLedger(String userId, Instant start, Instant end) {
        try {
            List<StorageUsageLedgerDTO> list = mediaServiceClient.getAllUserStorageLedger(userId, start, end, true);
            return list != null ? list : Collections.emptyList();
        } catch (Exception e) {
            log.error("Failed to fetch storage usage ledger from MediaService for user: {}", userId, e);
            throw new UpstreamServiceException("Unable to retrieve storage usage ledger from MediaService", e);
        }
    }

    private List<StorageUsageLedgerDTO> fetchPreviousLedgerSafely(String userId, Instant start, Instant end) {
        try {
            List<StorageUsageLedgerDTO> list = mediaServiceClient.getAllUserStorageLedger(userId, start, end, true);
            return list != null ? list : Collections.emptyList();
        } catch (Exception e) {
            log.warn("Unable to retrieve previous comparison period ledger for user {}: {}", userId, e.getMessage());
            return Collections.emptyList();
        }
    }

    private record FlowTotals(long uploadsBytes, long deletionsBytes) {}
}
