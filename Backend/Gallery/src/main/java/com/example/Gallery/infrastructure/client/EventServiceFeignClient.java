package com.example.Gallery.infrastructure.client;

import com.example.Gallery.api.dto.response.ShareToEventResponse;
import com.example.Gallery.infrastructure.client.dto.ShareFromGalleryInternalRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * OpenFeign contract for Gallery-to-Event internal operations.
 * Internal authentication headers are propagated automatically by FeignConfig.
 */
@FeignClient(name = "event-service", url = "${event.service.url:http://localhost:8083}")
public interface EventServiceFeignClient {

    @PostMapping("/internal/api/v1/events/{eventId}/media/from-gallery")
    ShareToEventResponse shareGalleryMediaToEvent(
            @PathVariable("eventId") String eventId,
            @RequestBody ShareFromGalleryInternalRequest request
    );
}
