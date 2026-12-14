package com.example.Event.api.controller;

import com.example.Event.api.dto.request.EventMediaRestoreRequest;
import com.example.Event.api.dto.request.MediaEventLookupRequest;
import com.example.Event.api.dto.request.ShareFromGalleryRequest;
import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.api.dto.response.EventInternalDetailResponse;
import com.example.Event.api.dto.response.ShareToEventResponse;
import com.example.Event.application.service.interfaces.IEventAccountPurgeService;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventGalleryShareService;
import com.example.Event.application.service.interfaces.IEventInternalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/internal/api/v1/events")
@RequiredArgsConstructor
@Tag(name = "Internal Event", description = "Internal communication endpoints for Billing and Media coordination")
public class EventInternalController {

    private final IEventInternalService internalService;
    private final IEventActivityLogService activityLogService;
    private final IEventGalleryShareService galleryShareService;
    private final IEventAccountPurgeService accountPurgeService;

    @GetMapping("/{eventId}")
    @Operation(summary = "Get event internal details for billing")
    public ResponseEntity<EventInternalDetailResponse> getEventInternal(@PathVariable String eventId) {
        return ResponseEntity.ok(internalService.getEventInternalDetail(eventId));
    }

    @GetMapping("/user/{userId}")
    @Operation(summary = "Get paged events owned by user for billing and storage explorer")
    public ResponseEntity<Page<EventInternalDetailResponse>> getUserEvents(
            @PathVariable String userId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ResponseEntity.ok(internalService.getUserEventsInternal(userId, page, size));
    }

    @PostMapping("/media-event-map")
    @Operation(summary = "Resolve owning event IDs for a bounded batch of approved media IDs")
    public ResponseEntity<Map<String, String>> resolveEventIdsByMediaIds(
            @Valid @RequestBody MediaEventLookupRequest request) {
        return ResponseEntity.ok(internalService.resolveEventIdsByMediaIds(request.mediaIds()));
    }

    @GetMapping("/activity")
    @Operation(summary = "Get event activity logs for billing and audit reporting")
    public ResponseEntity<Page<EventActivityLogResponse>> getEventActivity(
            @RequestParam String ownerUserId,
            @RequestParam(required = false) String eventId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @PageableDefault(size = 50, sort = "timestamp", direction = Sort.Direction.DESC) Pageable pageable) {
        log.info("Querying event activities | owner: {} | event: {} | period: {} to {}",
                ownerUserId, eventId, startDate, endDate);
        return ResponseEntity.ok(activityLogService.getActivityLogs(ownerUserId, eventId, startDate, endDate, pageable));
    }

    @PostMapping("/media/{mediaId}/restore")
    @Operation(summary = "Internal restore event media approval on Recycle Bin restore")
    public ResponseEntity<Void> restoreEventMedia(
            @PathVariable String mediaId,
            @RequestBody(required = false) EventMediaRestoreRequest request) {
        internalService.restoreEventMedia(mediaId, request);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{eventId}/media/from-gallery")
    @Operation(summary = "Internal clone of user Gallery media into an Event")
    public ResponseEntity<ShareToEventResponse> shareFromGallery(
            @PathVariable String eventId,
            @Valid @RequestBody ShareFromGalleryRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(galleryShareService.shareFromGallery(eventId, request));
    }

    @DeleteMapping("/user/{userId}")
    @Operation(summary = "Cascade permanently purge all Event data owned by or referencing userId")
    public ResponseEntity<Void> purgeAllUserEventData(@PathVariable String userId) {
        accountPurgeService.purgeAllUserEventData(userId);
        return ResponseEntity.noContent().build();
    }
}