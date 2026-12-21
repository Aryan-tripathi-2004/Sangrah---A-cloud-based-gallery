package com.example.Event.infrastructure.client;

import com.example.Event.infrastructure.client.dto.EmailNotificationRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * Pure declarative Feign Client contract for communicating with Email Service.
 */
@FeignClient(name = "email-service", url = "${email.service.url}")
public interface EmailServiceClient {

    @PostMapping("/internal/api/v1/email")
    String sendEmail(@RequestBody EmailNotificationRequest request);
}
