package com.example.Billing.shared.util;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

/**
 * Shared predicate helpers scoping ledger entries strictly to a chosen dashboard time window.
 */
public final class PeriodLedgerFilter {

    private PeriodLedgerFilter() {}

    public static Instant effectiveUploadAt(StorageUsageLedgerDTO doc) {
        if (doc == null) {
            return null;
        }
        return doc.startAt() != null ? doc.startAt() : doc.createdAt();
    }

    public static boolean isWithinPeriod(Instant timestamp, Instant periodStart, Instant periodEnd) {
        if (timestamp == null) {
            return false;
        }
        if (periodStart != null && timestamp.isBefore(periodStart)) {
            return false;
        }
        return periodEnd == null || !timestamp.isAfter(periodEnd);
    }

    public static boolean isUploadedInPeriod(StorageUsageLedgerDTO doc, Instant periodStart, Instant periodEnd) {
        return doc != null && isWithinPeriod(effectiveUploadAt(doc), periodStart, periodEnd);
    }

    public static boolean isActiveAsOfPeriodEnd(StorageUsageLedgerDTO doc, Instant periodStart, Instant periodEnd) {
        if (!isUploadedInPeriod(doc, periodStart, periodEnd)) {
            return false;
        }
        return doc.endAt() == null || (periodEnd != null && doc.endAt().isAfter(periodEnd));
    }

    public static List<StorageUsageLedgerDTO> filterUploadedInPeriod(
            List<StorageUsageLedgerDTO> entries, Instant periodStart, Instant periodEnd) {
        if (entries == null || entries.isEmpty()) {
            return Collections.emptyList();
        }
        return entries.stream()
                .filter(doc -> isUploadedInPeriod(doc, periodStart, periodEnd))
                .toList();
    }
}
