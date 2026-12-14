package com.example.Media.infrastructure.client;

import com.example.Media.infrastructure.client.dto.QuotaPolicyClientDTO;
import com.example.Media.infrastructure.client.dto.StorageThresholdAlertClientRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Resilient adapter over {@link BillingQuotaFeignClient} so uploads are never blocked
 * by BillingService quota telemetry or threshold-alert failures.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BillingQuotaClient {

    private final BillingQuotaFeignClient billingQuotaFeignClient;

    public Optional<QuotaPolicyClientDTO> fetchQuotaPolicy(String userId) {
        try {
            return Optional.ofNullable(billingQuotaFeignClient.fetchQuotaPolicy(userId));
        } catch (Exception ex) {
            log.warn("Failed fetching quota policy from BillingService for user {}: {}. Falling back to platform limit.",
                    userId, ex.getMessage());
            return Optional.empty();
        }
    }

    public void sendThresholdAlert(StorageThresholdAlertClientRequest request) {
        try {
            billingQuotaFeignClient.sendThresholdAlert(request);
        } catch (Exception ex) {
            log.warn("Failed dispatching storage threshold alert for user {}: {}", request.userId(), ex.getMessage());
        }
    }
}
