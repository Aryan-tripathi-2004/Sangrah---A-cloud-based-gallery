package com.example.Media.application.service.interfaces;

/**
 * Enforces the configurable platform storage limit (default 100 GB) combined with
 * user Billing Cost Control guardrails when configured strictly below the platform cap.
 */
public interface IMediaQuotaService {

    /**
     * Validates whether adding {@code additionalBytes} would violate either the platform cap
     * or an enabled Billing guardrail (when guardrail &lt; platform cap and actionOnLimit = BLOCK_UPLOADS).
     */
    void enforceUploadQuota(String userId, long additionalBytes);

    /**
     * Checks whether updated storage usage crossed an alert threshold or non-blocking SEND_ALERT guardrail
     * and dispatches an async/best-effort notification trigger to BillingService.
     */
    void notifyThresholdAfterUpload(String userId, long updatedUsedBytes);

    /**
     * Returns the effective storage limit in bytes for telemetry display
     * ({@code min(platformCap, billingLimit)} when guardrail is enabled and smaller than platform cap).
     */
    long resolveEffectiveDisplayLimitBytes(String userId);
}
