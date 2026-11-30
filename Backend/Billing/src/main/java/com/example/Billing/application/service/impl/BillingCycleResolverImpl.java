package com.example.Billing.application.service.impl;

import com.example.Billing.application.service.interfaces.IBillingCycleResolver;
import com.example.Billing.shared.util.BillingCalculator;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * Resolves billing cycle windows and enforces clamped prorated GB-day math matching MongoDB telemetry pipelines.
 */
@Service
public class BillingCycleResolverImpl implements IBillingCycleResolver {

    private static final long MILLIS_PER_DAY = 86_400_000L;

    @Override
    public BillingPeriod resolvePeriod(Instant startDate, Instant endDate) {
        Instant now = Instant.now();
        YearMonth currentMonth = YearMonth.now(ZoneOffset.UTC);
        Instant resolvedStart = startDate != null
                ? startDate
                : currentMonth.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant resolvedRequestedEnd = endDate != null
                ? endDate
                : currentMonth.atEndOfMonth().atTime(23, 59, 59, 999_000_000).toInstant(ZoneOffset.UTC);
        if (resolvedStart.isAfter(resolvedRequestedEnd)) {
            Instant swap = resolvedStart;
            resolvedStart = resolvedRequestedEnd;
            resolvedRequestedEnd = swap;
        }
        Instant effectiveEnd = resolvedRequestedEnd.isAfter(now) ? now : resolvedRequestedEnd;
        return new BillingPeriod(resolvedStart, resolvedRequestedEnd, effectiveEnd, now);
    }

    @Override
    public BillingPeriod resolvePreviousPeriod(BillingPeriod currentPeriod) {
        LocalDate startLocal = currentPeriod.startDate().atZone(ZoneOffset.UTC).toLocalDate();
        LocalDate endLocal = currentPeriod.requestedEndDate().atZone(ZoneOffset.UTC).toLocalDate();

        if (startLocal.getDayOfMonth() == 1
                && (endLocal.equals(YearMonth.from(startLocal).atEndOfMonth())
                || endLocal.equals(startLocal.plusMonths(1).withDayOfMonth(1)))) {
            YearMonth prevMonth = YearMonth.from(startLocal).minusMonths(1);
            Instant prevStart = prevMonth.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
            Instant prevEnd = prevMonth.atEndOfMonth().atTime(23, 59, 59, 999_000_000).toInstant(ZoneOffset.UTC);
            return new BillingPeriod(prevStart, prevEnd, prevEnd, currentPeriod.now());
        }

        long spanMillis = Math.max(Duration.between(currentPeriod.startDate(), currentPeriod.effectiveEndDate()).toMillis(), MILLIS_PER_DAY);
        Instant prevEnd = currentPeriod.startDate().minus(1, ChronoUnit.MILLIS);
        Instant prevStart = prevEnd.minusMillis(spanMillis);
        return new BillingPeriod(prevStart, prevEnd, prevEnd, currentPeriod.now());
    }

    @Override
    public double calculateClampedGbDays(
            Long sizeBytes,
            Instant startAt,
            Instant endAt,
            Instant periodStart,
            Instant effectivePeriodEnd) {
        if (sizeBytes == null || sizeBytes <= 0 || startAt == null || periodStart == null || effectivePeriodEnd == null) {
            return 0.0;
        }
        Instant effectiveStart = startAt.isBefore(periodStart) ? periodStart : startAt;
        Instant rawEnd = endAt != null ? endAt : effectivePeriodEnd;
        Instant effectiveEnd = rawEnd.isAfter(effectivePeriodEnd) ? effectivePeriodEnd : rawEnd;
        if (effectiveStart.isAfter(effectiveEnd)) {
            return 0.0;
        }

        long diffMillis = Duration.between(effectiveStart, effectiveEnd).toMillis();
        long days = (diffMillis / MILLIS_PER_DAY) + 1L;
        return ((double) sizeBytes / BillingCalculator.BYTES_PER_GB) * days;
    }
}
