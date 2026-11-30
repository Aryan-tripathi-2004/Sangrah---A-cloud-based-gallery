package com.example.Event.api.controller;

import com.example.Event.api.dto.request.EventMediaRestoreRequest;
import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.api.dto.response.EventInternalDetailResponse;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventInternalService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@Slf4j
@RestController
@RequestMapping("/internal/api/v1/events")
@RequiredArgsConstructor
@Tag(name = "Internal Event", description = "Internal communication endpoints for Billing and Media coordination")
public class EventInternalController {

    private final IEventInternalService internalService;
    private final IEventActivityLogService activityLogService;

    @GetMapping("/{eventId}")
    @Operation(summary = "Get event internal details for billing")
    public ResponseEntity<EventInternalDetailResponse> getEventInternal(@PathVariable String eventId) {
        return ResponseEntity.ok(internalService.getEventInternalDetail(eventId));
    }

    @GetMapping("/user/{userId}")
    @Operation(summary = "Get all events owned by user for billing and storage explorer")
    public ResponseEntity<List<EventInternalDetailResponse>> getUserEvents(@PathVariable String userId) {
        return ResponseEntity.ok(internalService.getUserEventsInternal(userId));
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
        Sort sort = pageable.getSort().isSorted() ? pageable.getSort() : Sort.by(Sort.Direction.DESC, "timestamp");
        Pageable bounded = PageRequest.of(
                Math.max(0, pageable.getPageNumber()),
                Math.min(100, Math.max(1, pageable.getPageSize())),
                sort);
        return ResponseEntity.ok(activityLogService.getActivityLogs(ownerUserId, eventId, startDate, endDate, bounded));
    }

    @PostMapping("/media/{mediaId}/restore")
    @Operation(summary = "Internal restore event media approval on Recycle Bin restore")
    public ResponseEntity<Void> restoreEventMedia(
            @PathVariable String mediaId,
            @RequestBody(required = false) EventMediaRestoreRequest request) {
        internalService.restoreEventMedia(mediaId, request);
        return ResponseEntity.ok().build();
    }
}