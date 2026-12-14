package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.application.service.interfaces.ITimeTrendCalculator;
import com.example.Billing.shared.util.BillingCalculator;
import com.example.Billing.shared.util.PeriodLedgerFilter;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Computes consistent upload, deletion, net change, active storage, and estimated daily cost series.
 */
@Service
@RequiredArgsConstructor
public class TimeTrendCalculatorImpl implements ITimeTrendCalculator {

    private static final DateTimeFormatter FULL_DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d, yyyy");
    private static final DateTimeFormatter SHORT_DATE_FORMAT = DateTimeFormatter.ofPattern("MMM d");

    private static final BigDecimal BYTES_PER_GB_BD = BigDecimal.valueOf(BillingCalculator.BYTES_PER_GB);

    private final BillingCalculator calculator;

    @Override
    public TrendSummary calculateTrend(
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant periodEnd,
            SamplingMode mode) {

        LocalDate startDate = periodStart.atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate endDate = periodEnd.atZone(ZoneOffset.UTC).toLocalDate();
        long periodStartMs = periodStart.toEpochMilli();
        CompiledEntries compiled = compileEntries(entries);
        List<TrendPoint> points = mode == SamplingMode.ANALYTICS_UP_TO_45_BUCKETS
                ? buildSampledBuckets(compiled, startDate, endDate, periodStartMs)
                : buildSteppedBuckets(compiled, startDate, endDate, periodStartMs);

        long peakStorage = 0L;
        Instant peakDate = periodStart;
        long activeSum = 0L;

        for (TrendPoint pt : points) {
            long active = pt.cumulativeActiveStorageBytes();
            activeSum += active;
            if (active > peakStorage) {
                peakStorage = active;
                peakDate = pt.timestamp();
            }
        }

        long avgStorage = points.isEmpty() ? 0L : activeSum / points.size();
        return new TrendSummary(points, avgStorage, peakStorage, peakDate);
    }

    private List<TrendPoint> buildSteppedBuckets(
            CompiledEntries entries,
            LocalDate startDate,
            LocalDate endDate,
            long periodStartMs) {
        long daysBetween = ChronoUnit.DAYS.between(startDate, endDate);
        int stepDays = daysBetween > 60 ? (int) Math.ceil((double) daysBetween / 30.0) : 1;

        List<TrendPoint> points = new ArrayList<>();
        for (LocalDate current = startDate; !current.isAfter(endDate); current = current.plusDays(stepDays)) {
            Instant windowStart = current.atStartOfDay(ZoneOffset.UTC).toInstant();
            Instant windowEnd = current.plusDays(stepDays).atStartOfDay(ZoneOffset.UTC).toInstant();
            points.add(computeBucket(entries, current, windowStart, windowEnd, periodStartMs, true));
        }
        return points;
    }

    private List<TrendPoint> buildSampledBuckets(
            CompiledEntries entries,
            LocalDate startDate,
            LocalDate endDate,
            long periodStartMs) {
        long totalDays = Math.max(1L, ChronoUnit.DAYS.between(startDate, endDate) + 1);
        int numPoints = (int) Math.min(45L, totalDays);
        double step = totalDays > 1 ? (double) (totalDays - 1) / (numPoints - 1) : 0.0;

        List<TrendPoint> points = new ArrayList<>(numPoints);
        for (int i = 0; i < numPoints; i++) {
            LocalDate current = startDate.plusDays(Math.round(i * step));
            Instant windowStart = current.atStartOfDay(ZoneOffset.UTC).toInstant();
            Instant windowEnd = current.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            points.add(computeBucket(entries, current, windowStart, windowEnd, periodStartMs, false));
        }
        return points;
    }

    private TrendPoint computeBucket(
            CompiledEntries entries,
            LocalDate date,
            Instant windowStart,
            Instant windowEnd,
            long periodStartMs,
            boolean inclusiveEndBound) {

        long wsMs = windowStart.toEpochMilli();
        long weMs = windowEnd.toEpochMilli();

        long uploadsBytes = 0L;
        long deletionsBytes = 0L;
        long activeStorage = 0L;
        int activeFileCount = 0;

        for (int i = 0; i < entries.count(); i++) {
            long size = entries.sizes()[i];
            long startMs = entries.starts()[i];
            long endMs = entries.ends()[i];

            if (startMs != Long.MIN_VALUE && startMs >= periodStartMs && startMs >= wsMs && startMs < weMs) {
                uploadsBytes += size;
            }
            if (endMs != Long.MAX_VALUE && endMs >= periodStartMs && endMs >= wsMs && endMs < weMs) {
                deletionsBytes += size;
            }
            boolean started = startMs != Long.MIN_VALUE && startMs >= periodStartMs
                    && (inclusiveEndBound ? startMs <= weMs : startMs < weMs);
            boolean activeAtWindow = endMs == Long.MAX_VALUE || (inclusiveEndBound ? endMs > weMs : endMs > wsMs);
            if (started && activeAtWindow) {
                activeStorage += size;
                activeFileCount++;
            }
        }

        BigDecimal gbAmount = activeStorage > 0L
                ? BigDecimal.valueOf(activeStorage).divide(BYTES_PER_GB_BD, 6, RoundingMode.HALF_UP)
                : BigDecimal.ZERO.setScale(6, RoundingMode.HALF_UP);
        BigDecimal dailyCost = activeStorage > 0L
                ? calculator.calculateCost(gbAmount)
                : BigDecimal.ZERO.setScale(4, RoundingMode.HALF_UP);

        return new TrendPoint(
                date.format(FULL_DATE_FORMAT),
                date.format(SHORT_DATE_FORMAT),
                windowStart,
                uploadsBytes,
                deletionsBytes,
                uploadsBytes - deletionsBytes,
                activeStorage,
                dailyCost,
                activeFileCount
        );
    }

    private CompiledEntries compileEntries(List<StorageUsageLedgerDTO> entries) {
        if (entries == null || entries.isEmpty()) {
            return new CompiledEntries(0, new long[0], new long[0], new long[0]);
        }
        int n = entries.size();
        long[] sizes = new long[n];
        long[] starts = new long[n];
        long[] ends = new long[n];
        for (int i = 0; i < n; i++) {
            StorageUsageLedgerDTO doc = entries.get(i);
            sizes[i] = doc.sizeBytes() != null ? doc.sizeBytes() : 0L;
            Instant uploadAt = PeriodLedgerFilter.effectiveUploadAt(doc);
            starts[i] = uploadAt != null ? uploadAt.toEpochMilli() : Long.MIN_VALUE;
            ends[i] = doc.endAt() != null ? doc.endAt().toEpochMilli() : Long.MAX_VALUE;
        }
        return new CompiledEntries(n, sizes, starts, ends);
    }

    private record CompiledEntries(int count, long[] sizes, long[] starts, long[] ends) {}
}
