package com.example.Media.infrastructure.client;

import com.example.Media.infrastructure.client.dto.QuotaPolicyClientDTO;
import com.example.Media.infrastructure.client.dto.StorageThresholdAlertClientRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Declarative OpenFeign contract for internal BillingService quota and alert endpoints.
 * Relies on the global {@code FeignConfig} interceptor for internal perimeter authentication.
 */
@FeignClient(
        name = "billing-service-media",
        url = "${billing.service.url:http://localhost:8084}"
)
public interface BillingQuotaFeignClient {

    @GetMapping("/internal/api/v1/billing/settings/{userId}/quota-policy")
    QuotaPolicyClientDTO fetchQuotaPolicy(@PathVariable("userId") String userId);

    @PostMapping("/internal/api/v1/billing/alerts/storage-threshold")
    void sendThresholdAlert(@RequestBody StorageThresholdAlertClientRequest request);
}
