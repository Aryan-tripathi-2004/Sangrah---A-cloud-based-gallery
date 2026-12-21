package com.example.Event.api.controller;

import com.example.Event.api.annotation.CurrentUserId;
import com.example.Event.api.dto.response.RequestsHubResponses;
import com.example.Event.application.service.interfaces.IEventRequestsHubService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/events/requests")
@RequiredArgsConstructor
public class EventRequestsHubController {

    private final IEventRequestsHubService requestsHubService;

    @GetMapping("/summary")
    @Operation(summary = "Get counts of pending and processed access + media moderation requests")
    public ResponseEntity<RequestsHubResponses.Summary> getSummary(@CurrentUserId String userId) {
        return ResponseEntity.ok(requestsHubService.getSummary(userId));
    }

    @GetMapping("/access")
    @Operation(summary = "List pending event access requests across owner and reviewer collaborator events")
    public ResponseEntity<List<RequestsHubResponses.PendingAccessItem>> getPendingAccess(
            @CurrentUserId String userId,
            @RequestParam(required = false) String eventId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        return ResponseEntity.ok(requestsHubService.getPendingAccessRequests(userId, eventId, page, size));
    }

    @GetMapping("/media")
    @Operation(summary = "List pending media upload requests grouped by event and uploader")
    public ResponseEntity<List<RequestsHubResponses.PendingMediaUploaderGroup>> getPendingMedia(
            @CurrentUserId String userId,
            @RequestParam(required = false) String eventId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        return ResponseEntity.ok(requestsHubService.getPendingMediaRequests(userId, eventId, page, size));
    }

    @GetMapping("/processed")
    @Operation(summary = "List processed access and media moderation decisions")
    public ResponseEntity<List<RequestsHubResponses.ProcessedItem>> getProcessed(
            @CurrentUserId String userId,
            @RequestParam(required = false, defaultValue = "ALL") String kind,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "100") int size) {
        return ResponseEntity.ok(requestsHubService.getProcessedRequests(userId, kind, page, size));
    }
}
