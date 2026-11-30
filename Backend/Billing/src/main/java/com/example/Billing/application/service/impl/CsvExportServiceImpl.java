package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;
import com.example.Billing.application.service.interfaces.ICsvExportService;
import com.example.Billing.shared.util.BillingCalculator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Generates RFC-4180 compliant billing CSV exports with spreadsheet formula-injection neutralization.
 */
@Service
@RequiredArgsConstructor
public class CsvExportServiceImpl implements ICsvExportService {

    private final BillingCalculator calculator;

    @Override
    public String sanitizeCsvCell(String rawValue) {
        if (rawValue == null) {
            return "";
        }
        String sanitized = rawValue;
        String trimmedStart = sanitized.stripLeading();
        if (!trimmedStart.isEmpty()) {
            char first = trimmedStart.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                sanitized = "'" + sanitized;
            }
        }
        boolean needsQuotes = sanitized.contains(",")
                || sanitized.contains("\"")
                || sanitized.contains("\n")
                || sanitized.contains("\r");
        if (!needsQuotes) {
            return sanitized;
        }
        return "\"" + sanitized.replace("\"", "\"\"") + "\"";
    }

    @Override
    public byte[] exportBillingDashboardCsv(String userId, BillingDashboardResponse dashboard) {
        StringBuilder sb = new StringBuilder();
        sb.append("Section,Item,Category,Files,StorageBytes,EstimatedCost(")
          .append(sanitizeCsvCell(calculator.getCurrency()))
          .append(")\n");

        List<BillingDashboardResponse.DomainBreakdownItemDTO> storageBreakdown = dashboard.storageBreakdown();
        if (storageBreakdown != null) {
            for (BillingDashboardResponse.DomainBreakdownItemDTO domain : storageBreakdown) {
                sb.append(csvRow(
                        "Domain",
                        domain.displayName(),
                        domain.domain(),
                        safeInt(domain.fileCount()),
                        safeLong(domain.bytes()),
                        safeCost(domain.cost())
                ));
            }
        }

        List<BillingDashboardResponse.EventBillingItemDTO> events = dashboard.eventBreakdown();
        if (events != null) {
            for (BillingDashboardResponse.EventBillingItemDTO ev : events) {
                int totalFiles = safeInt(ev.coversCount()) + safeInt(ev.eventImagesCount()) + safeInt(ev.eventVideosCount());
                sb.append(csvRow(
                        "Event",
                        ev.eventName(),
                        ev.visibility(),
                        totalFiles,
                        safeLong(ev.totalSize()),
                        safeCost(ev.totalBill())
                ));
            }
        }

        BillingDashboardResponse.StorageSummaryDTO summary = dashboard.summary();
        if (summary != null) {
            sb.append(csvRow(
                    "Summary",
                    "AccruedTotal",
                    userId,
                    safeInt(summary.activeFileCount()),
                    safeLong(summary.activeStorageBytes()),
                    safeCost(summary.currentBillAccrued())
            ));
        }

        return sb.toString().getBytes(StandardCharsets.UTF_8);
    }

    private String csvRow(String section, String item, String category, int files, long bytes, String cost) {
        return String.join(",",
                sanitizeCsvCell(section),
                sanitizeCsvCell(item),
                sanitizeCsvCell(category),
                String.valueOf(files),
                String.valueOf(bytes),
                sanitizeCsvCell(cost)
        ) + "\n";
    }

    private int safeInt(Integer value) {
        return value != null ? value : 0;
    }

    private long safeLong(Long value) {
        return value != null ? value : 0L;
    }

    private String safeCost(BigDecimal value) {
        return value != null ? value.toPlainString() : "0.00";
    }
}
