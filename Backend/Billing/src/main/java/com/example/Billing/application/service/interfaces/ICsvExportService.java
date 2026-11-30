package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;

/**
 * Contract for sanitizing and serializing billing telemetry reports into RFC-4180 CSV payloads.
 */
public interface ICsvExportService {

    /**
     * Escapes a single CSV field and neutralizes formula-injection prefixes per OWASP guidelines.
     */
    String sanitizeCsvCell(String rawValue);

    /**
     * Generates an RFC-4180 UTF-8 CSV ledger export for the given dashboard payload.
     */
    byte[] exportBillingDashboardCsv(String userId, BillingDashboardResponse dashboard);
}
