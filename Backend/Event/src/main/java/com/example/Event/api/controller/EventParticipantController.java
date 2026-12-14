package com.example.Event.api.controller;

import com.example.Event.api.annotation.CurrentUserId;
import com.example.Event.api.dto.request.CollaboratorPermissionsRequest;
import com.example.Event.api.dto.response.CollaboratorMutationResponse;
import com.example.Event.api.dto.response.EventParticipantsResponse;
import com.example.Event.application.service.interfaces.IEventParticipantService;
import io.swagger.v3.oas.annotations.Operation;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/events/{eventId}/participants")
@RequiredArgsConstructor
public class EventParticipantController {

    private final IEventParticipantService participantService;

    @GetMapping
    @Operation(summary = "List participants")
    public ResponseEntity<EventParticipantsResponse> list(
            @PathVariable String eventId,
            @CurrentUserId String userId,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return ResponseEntity.ok(participantService.listParticipants(eventId, userId, page, size));
    }

    @PostMapping("/{participantUserId}/promote")
    @Operation(summary = "Promote approved guest to collaborator")
    public ResponseEntity<CollaboratorMutationResponse> promoteToCollaborator(
            @PathVariable String eventId,
            @PathVariable String participantUserId,
            @RequestBody(required = false) CollaboratorPermissionsRequest permissions,
            @CurrentUserId String requesterUserId) {
        return ResponseEntity.ok(participantService.promoteGuestToCollaborator(
                eventId, participantUserId, permissions, requesterUserId));
    }

    @DeleteMapping("/{participantUserId}")
    @Operation(summary = "Remove participant")
    public ResponseEntity<Void> remove(
            @PathVariable String eventId,
            @PathVariable String participantUserId,
            @CurrentUserId String requesterUserId) {
        participantService.removeParticipant(eventId, participantUserId, requesterUserId);
        return ResponseEntity.noContent().build();
    }
}
