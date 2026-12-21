package com.example.Billing.infrastructure.client.dto;

import java.util.List;

/**
 * Bounded batch lookup request sent to EventService to resolve event IDs for legacy media ledger rows.
 */
public record MediaEventLookupRequest(List<String> mediaIds) {}
