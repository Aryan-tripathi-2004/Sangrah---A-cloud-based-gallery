package com.example.Event.api.controller;

import com.example.Event.api.annotation.CurrentUserId;
import com.example.Event.api.dto.request.MediaModerationRequest;
import com.example.Event.api.dto.response.EventMediaCollectionResponse;
import com.example.Event.api.dto.response.EventMediaModerationResponse;
import com.example.Event.api.dto.response.EventMediaUploadResponse;
import com.example.Event.api.dto.response.MessageResponse;
import com.example.Event.application.service.interfaces.IEventMediaLifecycleService;
import com.example.Event.application.service.interfaces.IEventModerationService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@Validated
@RestController
@RequestMapping("/api/v1/events/{eventId}")
@RequiredArgsConstructor
public class EventMediaController {
    private final IEventMediaLifecycleService mediaLifecycleService;
    private final IEventModerationService moderationService;

    @PostMapping("/media")
    @Operation(summary = "Upload event media")
    public ResponseEntity<EventMediaUploadResponse> upload(
            @PathVariable String eventId,
            @RequestParam("file") MultipartFile file,
            @CurrentUserId String userId,
            @RequestHeader(value = "X-User-Email", required = false) String userEmail) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(mediaLifecycleService.uploadMedia(eventId, file, userId, userEmail));
    }

    @GetMapping("/media")
    @Operation(summary = "Get event media collection", description = "Use ?view=timeline to group media sequentially (supports pagination with page and size)")
    public ResponseEntity<EventMediaCollectionResponse> getMediaCollection(
            @PathVariable String eventId,
            @RequestHeader(value = "X-User-Id", required = false) String userId,
            @RequestParam(defaultValue = "list") String view,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ResponseEntity.ok(mediaLifecycleService.getMediaCollection(eventId, userId, view, page, size));
    }

    @GetMapping(value = "/media/{mediaId}")
    @Operation(summary = "Get event media details or file stream")
    public ResponseEntity<?> getMedia(
            @PathVariable String eventId,
            @PathVariable String mediaId,
            @RequestHeader(value = HttpHeaders.ACCEPT, required = false) String acceptHeader,
            @RequestHeader(value = HttpHeaders.RANGE, required = false) String rangeHeader,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        return mediaLifecycleService.getMediaResponse(eventId, mediaId, acceptHeader, rangeHeader, userId);
    }

    @PatchMapping("/media/{mediaId}/status")
    @Operation(summary = "Update media moderation status")
    public ResponseEntity<EventMediaModerationResponse> updateMediaStatus(
            @PathVariable String eventId,
            @PathVariable String mediaId,
            @Valid @RequestBody MediaModerationRequest request,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(moderationService.moderateMedia(eventId, mediaId, request, userId));
    }

    @DeleteMapping("/media/{mediaId}")
    @Operation(summary = "Delete event media")
    public ResponseEntity<MessageResponse> delete(
            @PathVariable String eventId,
            @PathVariable String mediaId,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(mediaLifecycleService.deleteMedia(eventId, mediaId, userId));
    }
}
