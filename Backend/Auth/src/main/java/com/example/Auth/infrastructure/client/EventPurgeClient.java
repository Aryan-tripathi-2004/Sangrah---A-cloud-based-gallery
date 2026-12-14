package com.example.Auth.infrastructure.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "event-purge-auth", url = "${event.service.url}")
public interface EventPurgeClient {

    @DeleteMapping("/internal/api/v1/events/user/{userId}")
    void deleteUserEvents(@PathVariable("userId") String userId);
}
