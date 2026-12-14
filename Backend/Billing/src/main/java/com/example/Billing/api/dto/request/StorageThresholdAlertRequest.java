package com.example.Billing.api.dto.request;

import jakarta.validation.constraints.NotBlank;

public record StorageThresholdAlertRequest(
        @NotBlank String userId,
        long usedBytes,
        long limitBytes,
        int percentUsed,
        String reason
) {
}
