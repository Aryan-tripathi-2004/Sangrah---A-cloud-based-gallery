package com.example.Event.infrastructure.client;

import com.example.Event.infrastructure.client.dto.AuthUserLookupResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.Collection;
import java.util.Map;

/**
 * Pure declarative Feign Client contract for communicating with Auth Service.
 * Adheres strictly to the Single Responsibility Principle (SRP).
 */
@FeignClient(name = "auth-service", url = "${auth.service.url}")
public interface UserServiceClient {

    @GetMapping("/internal/api/v1/users")
    AuthUserLookupResponse findUser(
            @RequestParam(value = "id", required = false) String id,
            @RequestParam(value = "email", required = false) String email
    );

    @PostMapping("/internal/api/v1/users/batch")
    Map<String, AuthUserLookupResponse> findUsersBatch(@RequestBody Collection<String> userIds);

    @GetMapping("/internal/api/v1/users/public-status")
    Boolean isUserProfilePublic(@RequestParam("userId") String userId);
}
