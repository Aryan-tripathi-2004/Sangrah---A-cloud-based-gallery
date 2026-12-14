package com.example.Media.infrastructure.client.dto;

public record QuotaPolicyClientDTO(
        boolean storageLimitEnabled,
        long storageLimitBytes,
        String actionOnLimit,
        boolean storageUsageAlertEnabled,
        int storageUsageAlertThresholdPercent
) {
}
