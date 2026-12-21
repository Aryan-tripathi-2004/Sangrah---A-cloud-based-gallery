package com.example.Media.infrastructure.client.dto;

public record StorageThresholdAlertClientRequest(
        String userId,
        long usedBytes,
        long limitBytes,
        int percentUsed,
        String reason
) {
}
