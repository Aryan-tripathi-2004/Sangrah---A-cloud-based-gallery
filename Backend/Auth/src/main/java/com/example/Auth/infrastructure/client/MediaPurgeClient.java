package com.example.Auth.infrastructure.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "media-purge-auth", url = "${media.service.url}")
public interface MediaPurgeClient {

    @DeleteMapping("/internal/api/v1/media/user/{userId}/purge")
    void purgeUserMedia(@PathVariable("userId") String userId);
}
