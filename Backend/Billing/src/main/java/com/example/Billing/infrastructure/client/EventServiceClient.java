package com.example.Billing.infrastructure.client;

import com.example.Billing.infrastructure.client.dto.EventActivityLogDTO;
import com.example.Billing.infrastructure.client.dto.EventInternalDetailDTO;
import com.example.Billing.infrastructure.client.dto.EventMediaRestoreRequest;
import com.example.Billing.infrastructure.client.dto.MediaEventLookupRequest;
import com.example.Billing.infrastructure.client.dto.SpringPageDTO;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

@FeignClient(
    name = "event-service",
    url = "${event.service.url}"
)
public interface EventServiceClient {

    @GetMapping("/internal/api/v1/events/{eventId}")
    EventInternalDetailDTO getEventDetails(@PathVariable("eventId") String eventId);

    @GetMapping("/internal/api/v1/events/user/{userId}")
    SpringPageDTO<EventInternalDetailDTO> getUserEvents(
        @PathVariable("userId") String userId,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "100") int size
    );

    @PostMapping("/internal/api/v1/events/media-event-map")
    Map<String, String> resolveEventIdsByMediaIds(@RequestBody MediaEventLookupRequest request);

    @GetMapping("/internal/api/v1/events/activity")
    SpringPageDTO<EventActivityLogDTO> getEventActivity(
        @RequestParam("ownerUserId") String ownerUserId,
        @RequestParam(value = "eventId", required = false) String eventId,
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "50") int size
    );

    @PostMapping("/internal/api/v1/events/media/{mediaId}/restore")
    ResponseEntity<Void> restoreEventMedia(
        @PathVariable("mediaId") String mediaId,
        @RequestBody(required = false) EventMediaRestoreRequest request
    );
}
