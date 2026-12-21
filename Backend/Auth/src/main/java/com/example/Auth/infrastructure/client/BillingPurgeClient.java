package com.example.Auth.infrastructure.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "billing-purge-auth", url = "${billing.service.url}")
public interface BillingPurgeClient {

    @DeleteMapping("/internal/api/v1/billing/user/{userId}")
    void deleteUserBilling(@PathVariable("userId") String userId);
}
