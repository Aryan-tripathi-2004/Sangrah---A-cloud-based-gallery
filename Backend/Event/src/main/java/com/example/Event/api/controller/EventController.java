package com.example.Event.api.controller;

import com.example.Event.api.annotation.CurrentUserId;
import com.example.Event.api.dto.request.AddCollaboratorRequest;
import com.example.Event.api.dto.request.EventRequest;
import com.example.Event.api.dto.request.EventUpdateRequest;
import com.example.Event.api.dto.request.UpdateCollaboratorPermissionsRequest;
import com.example.Event.api.dto.response.CollaboratorMutationResponse;
import com.example.Event.api.dto.response.CollaboratorsResponse;
import com.example.Event.api.dto.response.EventActivityLogResponse;
import com.example.Event.api.dto.response.EventCreateResponse;
import com.example.Event.api.dto.response.EventDeleteResponse;
import com.example.Event.api.dto.response.EventResponse;
import com.example.Event.api.dto.response.EventSummaryResponse;
import com.example.Event.api.dto.response.EventUpdateResponse;
import com.example.Event.api.dto.response.MessageResponse;
import com.example.Event.api.dto.response.UserEventMediaListResponse;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.application.service.interfaces.IEventMediaQueryService;
import com.example.Event.application.service.interfaces.IEventService;
import com.example.Event.shared.enums.EventScope;
import com.example.Event.shared.enums.EventVisibility;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@Validated
@RestController
@RequestMapping("/api/v1/events")
@RequiredArgsConstructor
public class EventController {
    private final IEventService eventService;
    private final IEventCollaboratorService collaboratorService;
    private final IEventMediaQueryService mediaQueryService;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Create event")
    public ResponseEntity<EventCreateResponse> create(
            @Valid @RequestPart("eventDetails") EventRequest request,
            @RequestPart(value = "coverMedia", required = false) MultipartFile coverMedia,
            @CurrentUserId String userId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(eventService.createEvent(request, coverMedia, userId));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Create event (JSON)")
    public ResponseEntity<EventCreateResponse> createJson(
            @Valid @RequestBody EventRequest request,
            @CurrentUserId String userId) {
        return ResponseEntity.status(HttpStatus.CREATED).body(eventService.createEvent(request, null, userId));
    }

    @GetMapping
    @Operation(summary = "Get filtered events collection")
    public ResponseEntity<Page<EventSummaryResponse>> getEvents(
            @RequestHeader(value = "X-User-Id", required = false) String userId,
            @RequestParam(defaultValue = "GLOBAL") EventScope scope,
            @RequestParam(required = false) EventVisibility visibility,
            @RequestParam(required = false) String accessStatus,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String sort,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ResponseEntity.ok(
                eventService.getEvents(userId, scope, visibility, accessStatus, search, sort, page, size));
    }

    @GetMapping("/public/user/{targetUserId}")
    @Operation(summary = "Get public/discoverable events created by a user whose profile is public")
    public ResponseEntity<Page<EventSummaryResponse>> getPublicProfileEvents(
            @PathVariable String targetUserId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ResponseEntity.ok(eventService.getPublicProfileEvents(targetUserId, page, size));
    }

    @GetMapping("/user/{targetUserId}/media")
    @Operation(summary = "Get active approved event media for profile view (all visibilities for owner; PUBLIC events only for others)")
    public ResponseEntity<UserEventMediaListResponse> getUserProfileMedia(
            @PathVariable String targetUserId,
            @RequestHeader(value = "X-User-Id", required = false) String viewerUserId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ResponseEntity.ok(mediaQueryService.getUserProfileMedia(targetUserId, viewerUserId, page, size));
    }

    @GetMapping("/{eventId}")
    @Operation(summary = "Get event")
    public ResponseEntity<EventResponse> byId(
            @PathVariable String eventId,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        return ResponseEntity.ok(eventService.getEvent(eventId, userId));
    }

    @GetMapping("/{eventId}/activity")
    @Operation(summary = "Get paginated event activity log (governed by owner ActivityVisibility setting)")
    public ResponseEntity<Page<EventActivityLogResponse>> getEventActivity(
            @PathVariable String eventId,
            @RequestHeader(value = "X-User-Id", required = false) String userId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ResponseEntity.ok(eventService.getEventActivity(eventId, userId, page, size));
    }

    @PutMapping(value = "/{eventId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Update event")
    public ResponseEntity<EventResponse> update(
            @PathVariable String eventId,
            @Valid @RequestPart("eventDetails") EventUpdateRequest eventDetails,
            @RequestPart(value = "coverMedia", required = false) MultipartFile coverMedia,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(eventService.updateEvent(eventId, eventDetails, coverMedia, userId));
    }

    @DeleteMapping("/{eventId}")
    @Operation(summary = "Soft-delete event and cascade soft-delete its media (cutoff 11:55 PM IST)")
    public ResponseEntity<EventDeleteResponse> deleteEvent(
            @PathVariable String eventId,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(eventService.deleteEvent(eventId, userId));
    }

    @PostMapping("/{eventId}/restore")
    @Operation(summary = "Restore soft-deleted event and recoverable media before 11:55 PM IST")
    public ResponseEntity<EventResponse> restoreEvent(
            @PathVariable String eventId,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(eventService.restoreEvent(eventId, userId));
    }

    @DeleteMapping("/{eventId}/permanent")
    @Operation(summary = "Permanently purge event and all its media immediately (available 24/7)")
    public ResponseEntity<EventDeleteResponse> permanentlyDeleteEvent(
            @PathVariable String eventId,
            @CurrentUserId String userId) {
        return ResponseEntity.ok(eventService.permanentlyDeleteEvent(eventId, userId));
    }

    @PostMapping("/{eventId}/collaborators")
    @Operation(summary = "Add collaborator to event")
    public ResponseEntity<CollaboratorMutationResponse> addCollaborator(
            @PathVariable String eventId,
            @Valid @RequestBody AddCollaboratorRequest request,
            @CurrentUserId String userId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(collaboratorService.addCollaborator(eventId, request, userId));
    }

    @GetMapping("/{eventId}/collaborators")
    @Operation(summary = "Get event collaborators")
    public ResponseEntity<CollaboratorsResponse> getCollaborators(
            @PathVariable String eventId,
            @RequestHeader(value = "X-User-Id", required = false) String userId) {
        return ResponseEntity.ok(collaboratorService.getCollaborators(eventId, userId));
    }

    @DeleteMapping("/{eventId}/collaborators/{userId}")
    @Operation(summary = "Remove collaborator from event")
    public ResponseEntity<MessageResponse> removeCollaborator(
            @PathVariable String eventId,
            @PathVariable String userId,
            @CurrentUserId String requesterUserId) {
        return ResponseEntity.ok(collaboratorService.removeCollaborator(eventId, userId, requesterUserId));
    }

    @PatchMapping("/{eventId}/collaborators/{userId}")
    @Operation(summary = "Update collaborator permissions")
    public ResponseEntity<CollaboratorMutationResponse> updateCollaboratorPermissions(
            @PathVariable String eventId,
            @PathVariable String userId,
            @Valid @RequestBody UpdateCollaboratorPermissionsRequest request,
            @CurrentUserId String requesterUserId) {
        return ResponseEntity.ok(collaboratorService.updateCollaboratorPermissions(eventId, userId, request, requesterUserId));
    }
}
