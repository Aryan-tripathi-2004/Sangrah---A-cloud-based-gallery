package com.example.Billing.api.dto.response;

public record QuotaPolicyDTO(
        boolean storageLimitEnabled,
        long storageLimitBytes,
        String actionOnLimit,
        boolean storageUsageAlertEnabled,
        int storageUsageAlertThresholdPercent
) {
}
