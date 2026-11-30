package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * Shared time-series bucket calculator for Billing Overview and Usage Analytics charts.
 */
public interface ITimeTrendCalculator {

    enum SamplingMode {
        OVERVIEW_DAILY_OR_MONTHLY,
        ANALYTICS_UP_TO_45_BUCKETS
    }

    record TrendPoint(
            String fullDate,
            String shortDate,
            Instant timestamp,
            Long uploadsBytes,
            Long deletionsBytes,
            Long netStorageBytes,
            Long cumulativeActiveStorageBytes,
            BigDecimal estimatedDailyCost,
            Integer activeFileCount
    ) {}

    record TrendSummary(
            List<TrendPoint> points,
            long avgStorageBytes,
            long peakStorageBytes,
            Instant peakStorageDate
    ) {}

    TrendSummary calculateTrend(
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant periodEnd,
            SamplingMode mode
    );
}
