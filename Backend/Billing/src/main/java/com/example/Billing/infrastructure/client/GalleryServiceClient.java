package com.example.Billing.infrastructure.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

/**
 * Feign Client for Gallery Service.
 * Provides inter-service communication with the Gallery microservice.
 */
@FeignClient(
    name = "gallery-service",
    url = "${gallery.service.url}"
)
public interface GalleryServiceClient {

    @PostMapping("/internal/api/v1/gallery/media/{mediaId}/restore")
    ResponseEntity<Void> restoreMedia(
        @PathVariable("mediaId") String mediaId,
        @RequestParam("userId") String userId
    );

    /**
     * Health check - verify Gallery service is up.
     */
    @GetMapping("/api/v1/gallery/health")
    String health();
}
