package com.example.Billing.application.service.interfaces;

import java.time.Instant;

/**
 * Single source of truth for resolving billing cycle bounds, effective upper bounds clamped to now,
 * previous comparison cycles, and prorated byte-day / GB-day calculations.
 */
public interface IBillingCycleResolver {

    record BillingPeriod(
            Instant startDate,
            Instant requestedEndDate,
            Instant effectiveEndDate,
            Instant now
    ) {}

    /**
     * Resolves an explicit or default current-month UTC billing period and clamps its effective end to {@code now}.
     */
    BillingPeriod resolvePeriod(Instant startDate, Instant endDate);

    /**
     * Resolves the immediately preceding comparison cycle of equal length (or prior calendar month when aligned).
     */
    BillingPeriod resolvePreviousPeriod(BillingPeriod currentPeriod);

    /**
     * Computes prorated GB-days for a single storage ledger entry clamped strictly to {@code [periodStart, effectivePeriodEnd]}.
     */
    double calculateClampedGbDays(
            Long sizeBytes,
            Instant startAt,
            Instant endAt,
            Instant periodStart,
            Instant effectivePeriodEnd
    );
}
