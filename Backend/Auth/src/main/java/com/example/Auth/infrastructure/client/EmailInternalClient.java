package com.example.Auth.infrastructure.client;

import com.example.Auth.infrastructure.client.dto.InternalEmailRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(name = "email-internal-auth", url = "${email.service.url}")
public interface EmailInternalClient {

    @PostMapping("/internal/api/v1/email")
    void sendEmail(@RequestBody InternalEmailRequest body);
}
