package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.AddCollaboratorRequest;
import com.example.Event.api.dto.request.CollaboratorPermissionsRequest;
import com.example.Event.api.dto.request.UpdateCollaboratorPermissionsRequest;
import com.example.Event.api.dto.response.CollaboratorMutationResponse;
import com.example.Event.api.dto.response.CollaboratorResponse;
import com.example.Event.api.dto.response.CollaboratorsResponse;
import com.example.Event.api.dto.response.MessageResponse;
import com.example.Event.application.service.interfaces.IEmailNotificationService;
import com.example.Event.application.service.interfaces.IEventAccessService;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.client.NotificationIntegrationService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.mapper.EventCollaboratorMapper;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventCollaboratorServiceImpl implements IEventCollaboratorService {

    private final EventRepository eventRepository;
    private final NotificationIntegrationService notificationIntegrationService;
    private final IEmailNotificationService emailNotificationService;
    private final UserIntegrationService userIntegrationService;
    private final EventCollaboratorMapper collaboratorMapper;
    private final IEventActivityLogService activityLogService;

    @Override
    @Transactional
    public CollaboratorMutationResponse addCollaborator(
            String eventId,
            AddCollaboratorRequest request,
            String userId) {
        String collaboratorId = resolveCollaboratorUserId(request.userEmail());
        CollaboratorPermissionsRequest permissions = request.resolvedPermissions();

        EventDocument.EventCollaborator collaborator = addCollaboratorDocument(
                eventId,
                collaboratorId,
                permissions.uploadMediaOrFalse(),
                permissions.reviewMediaOrFalse(),
                permissions.reviewAccessRequestsOrFalse(),
                permissions.directUploadOrFalse(),
                permissions.deleteMediaOrFalse(),
                permissions.editEventDetailsOrFalse(),
                userId);

        EventDocument event = findEvent(eventId);
        String collaboratorName = userIntegrationService.getUserDisplayName(collaboratorId);
        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(event != null ? event.getTitle() : "Event")
                .ownerUserId(event != null ? event.getOwnerUserId() : userId)
                .actorUserId(userId)
                .actorName(userIntegrationService.getUserDisplayName(userId))
                .actorRole("OWNER")
                .actionType("COLLABORATOR_ADDED")
                .details("Added collaborator: " + collaboratorName)
                .timestamp(Instant.now())
                .build());

        return collaboratorMapper.toMutationResponse(
                enrichCollaborator(collaborator, request.userEmail()),
                "Collaborator added successfully");
    }

    @Override
    public CollaboratorsResponse getCollaborators(String eventId, String requesterUserId) {
        EventDocument event = findEvent(eventId);
        boolean isOwner = requesterUserId != null && requesterUserId.equals(event.getOwnerUserId());
        boolean isCollab = requesterUserId != null && isCollaborator(eventId, requesterUserId);
        if (event.getVisibility() == EventVisibility.PRIVATE && !isOwner && !isCollab) {
            throw new ForbiddenOperationException("Only event owner and collaborators can view private event collaborators");
        }
        if (event.getVisibility() == EventVisibility.PROTECTED && !isOwner && !isCollab && requesterUserId == null) {
            throw new ForbiddenOperationException("Authentication required to view collaborators");
        }
        List<CollaboratorResponse> collaborators = new ArrayList<>();
        for (EventDocument.EventCollaborator collaborator : getCollaboratorDocuments(eventId)) {
            if (collaborator.getUserId() == null || collaborator.getUserId().isBlank()) {
                log.warn("Found collaborator with empty userId in event {}", eventId);
                continue;
            }
            collaborators.add(enrichCollaborator(collaborator, null));
        }
        return collaboratorMapper.toCollaboratorsResponse(eventId, collaborators);
    }

    @Override
    @Transactional
    public MessageResponse removeCollaborator(
            String eventId,
            String collaboratorUserId,
            String userId) {
        if (collaboratorUserId == null || collaboratorUserId.isBlank() || "null".equals(collaboratorUserId)) {
            throw new DomainValidationException("Invalid collaborator ID. Cannot remove corrupted entries.");
        }

        String collaboratorName = userIntegrationService.getUserDisplayName(collaboratorUserId);
        removeCollaboratorDocument(eventId, collaboratorUserId, userId);

        EventDocument event = findEvent(eventId);
        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(event != null ? event.getTitle() : "Event")
                .ownerUserId(event != null ? event.getOwnerUserId() : userId)
                .actorUserId(userId)
                .actorName(userIntegrationService.getUserDisplayName(userId))
                .actorRole("OWNER")
                .actionType("COLLABORATOR_REMOVED")
                .details("Removed collaborator: " + collaboratorName)
                .timestamp(Instant.now())
                .build());

        return collaboratorMapper.toMessageResponse("Collaborator removed successfully");
    }

    @Override
    @Transactional
    public CollaboratorMutationResponse updateCollaboratorPermissions(
            String eventId,
            String collaboratorUserId,
            UpdateCollaboratorPermissionsRequest request,
            String userId) {
        CollaboratorPermissionsRequest permissions = request.permissions();

        EventDocument.EventCollaborator updated = updateCollaboratorDocument(
                eventId,
                collaboratorUserId,
                permissions.canUploadMedia(),
                permissions.canReviewMedia(),
                permissions.canReviewAccessRequests(),
                permissions.canDirectUpload(),
                permissions.canDeleteMedia(),
                permissions.canEditEventDetails(),
                userId);

        EventDocument event = findEvent(eventId);
        String collaboratorName = userIntegrationService.getUserDisplayName(collaboratorUserId);
        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(event != null ? event.getTitle() : "Event")
                .ownerUserId(event != null ? event.getOwnerUserId() : userId)
                .actorUserId(userId)
                .actorName(userIntegrationService.getUserDisplayName(userId))
                .actorRole("OWNER")
                .actionType("PERMISSIONS_UPDATED")
                .details("Updated permissions for collaborator: " + collaboratorName)
                .timestamp(Instant.now())
                .build());

        return collaboratorMapper.toMutationResponse(
                enrichCollaborator(updated, null),
                "Collaborator permissions updated successfully");
    }

    @Override
    public boolean hasPermission(String eventId, String userId, String permission) {
        EventDocument event = findEvent(eventId);
        if (userId == null || userId.isBlank()) {
            return false;
        }

        if (event.getOwnerUserId().equals(userId)) {
            return true;
        }

        if (event.getCollaborators() == null) {
            return false;
        }

        return event.getCollaborators().stream()
                .filter(collaborator -> userId.equals(collaborator.getUserId()))
                .anyMatch(collaborator -> hasPermission(collaborator, permission));
    }

    @Override
    public boolean isCollaborator(String eventId, String userId) {
        if (userId == null || userId.isBlank()) {
            return false;
        }

        EventDocument event = findEvent(eventId);
        if (event.getCollaborators() == null) {
            return false;
        }

        return event.getCollaborators().stream()
                .anyMatch(collaborator -> userId.equals(collaborator.getUserId()));
    }

    private List<EventDocument.EventCollaborator> getCollaboratorDocuments(String eventId) {
        EventDocument event = findEvent(eventId);
        return event.getCollaborators() != null ? event.getCollaborators() : Collections.emptyList();
    }

    private EventDocument.EventCollaborator addCollaboratorDocument(
            String eventId,
            String collaboratorId,
            Boolean canUploadMedia,
            Boolean canReviewMedia,
            Boolean canReviewAccessRequests,
            Boolean canDirectUpload,
            Boolean canDeleteMedia,
            Boolean canEditEventDetails,
            String ownerUserId) {
        EventDocument event = findEvent(eventId);
        validateOwner(event, ownerUserId);

        if (event.getCollaborators() != null) {
            boolean alreadyExists = event.getCollaborators().stream()
                    .anyMatch(collaborator -> collaboratorId.equals(collaborator.getUserId()));
            if (alreadyExists) {
                throw new DomainValidationException("User is already a collaborator on this event");
            }
        }

        EventDocument.EventCollaborator newCollaborator = EventDocument.EventCollaborator.builder()
                .userId(collaboratorId)
                .canUploadMedia(Boolean.TRUE.equals(canUploadMedia))
                .canReviewMedia(Boolean.TRUE.equals(canReviewMedia))
                .canReviewAccessRequests(Boolean.TRUE.equals(canReviewAccessRequests))
                .canDirectUpload(Boolean.TRUE.equals(canDirectUpload))
                .canDeleteMedia(Boolean.TRUE.equals(canDeleteMedia))
                .canEditEventDetails(Boolean.TRUE.equals(canEditEventDetails))
                .addedAt(Instant.now())
                .addedByUserId(ownerUserId)
                .build();

        if (event.getCollaborators() == null) {
            event.setCollaborators(new ArrayList<>());
        }
        event.getCollaborators().add(newCollaborator);
        eventRepository.save(event);

        notifyCollaboratorAdded(newCollaborator, event, ownerUserId);
        return newCollaborator;
    }

    private void removeCollaboratorDocument(String eventId, String collaboratorId, String ownerUserId) {
        EventDocument event = findEvent(eventId);
        validateOwner(event, ownerUserId);

        String eventTitle = event.getTitle();
        notifyCollaboratorRemoved(collaboratorId, eventId, eventTitle);

        if (event.getCollaborators() != null) {
            event.getCollaborators().removeIf(collaborator ->
                    collaborator.getUserId() == null || collaboratorId.equals(collaborator.getUserId()));
            eventRepository.save(event);
        }
    }

    private EventDocument.EventCollaborator updateCollaboratorDocument(
            String eventId,
            String collaboratorId,
            Boolean canUploadMedia,
            Boolean canReviewMedia,
            Boolean canReviewAccessRequests,
            Boolean canDirectUpload,
            Boolean canDeleteMedia,
            Boolean canEditEventDetails,
            String ownerUserId) {
        EventDocument event = findEvent(eventId);
        validateOwner(event, ownerUserId);

        Optional<EventDocument.EventCollaborator> collaborator = event.getCollaborators() == null
                ? Optional.empty()
                : event.getCollaborators().stream()
                        .filter(candidate -> collaboratorId.equals(candidate.getUserId()))
                        .findFirst();

        if (collaborator.isEmpty()) {
            throw new ResourceNotFoundException("Collaborator not found: " + collaboratorId);
        }

        EventDocument.EventCollaborator updated = collaborator.get();
        if (canUploadMedia != null) {
            updated.setCanUploadMedia(canUploadMedia);
        }
        if (canReviewMedia != null) {
            updated.setCanReviewMedia(canReviewMedia);
        }
        if (canReviewAccessRequests != null) {
            updated.setCanReviewAccessRequests(canReviewAccessRequests);
        }
        if (canDirectUpload != null) {
            updated.setCanDirectUpload(canDirectUpload);
        }
        if (canDeleteMedia != null) {
            updated.setCanDeleteMedia(canDeleteMedia);
        }
        if (canEditEventDetails != null) {
            updated.setCanEditEventDetails(canEditEventDetails);
        }

        eventRepository.save(event);
        return updated;
    }

    private String resolveCollaboratorUserId(String userEmail) {
        try {
            String collaboratorId = userIntegrationService.getUserIdByEmail(userEmail);
            if (collaboratorId == null || collaboratorId.isBlank()) {
                throw new DomainValidationException("User ID not found for email: " + userEmail);
            }
            return collaboratorId;
        } catch (DomainValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new DomainValidationException("Failed to find user: " + e.getMessage(), e);
        }
    }

    private CollaboratorResponse enrichCollaborator(EventDocument.EventCollaborator collaborator, String knownEmail) {
        UserIntegrationService.UserProfile profile = userIntegrationService.getUserProfile(collaborator.getUserId());
        String resolvedEmail = (knownEmail != null && !knownEmail.isBlank()) ? knownEmail : profile.email();
        return collaboratorMapper.toResponse(collaborator, resolvedEmail, profile.displayName(), profile.avatarUrl());
    }

    private void notifyCollaboratorAdded(
            EventDocument.EventCollaborator collaborator,
            EventDocument event,
            String ownerUserId) {
        try {
            String ownerEmail = userIntegrationService.getUserEmail(ownerUserId);
            notificationIntegrationService.notifyCollaboratorAdded(
                    collaborator.getUserId(),
                    event.getId(),
                    event.getTitle(),
                    ownerEmail);
        } catch (Exception e) {
            log.warn("Failed to send collaborator added notification: {}", e.getMessage());
        }

        try {
            String ownerName = userIntegrationService.getUserDisplayName(ownerUserId);
            String collaboratorEmail = userIntegrationService.getUserEmail(collaborator.getUserId());
            emailNotificationService.sendCollaboratorAddedEmail(collaboratorEmail, event.getTitle(), ownerName);
        } catch (Exception e) {
            log.warn("Failed to send collaborator added email: {}", e.getMessage());
        }
    }

    private void notifyCollaboratorRemoved(String collaboratorId, String eventId, String eventTitle) {
        try {
            notificationIntegrationService.notifyCollaboratorRemoved(collaboratorId, eventId, eventTitle);
        } catch (Exception e) {
            log.warn("Failed to send collaborator removed notification: {}", e.getMessage());
        }

        try {
            String collaboratorEmail = userIntegrationService.getUserEmail(collaboratorId);
            emailNotificationService.sendCollaboratorRemovedEmail(collaboratorEmail, eventTitle);
        } catch (Exception e) {
            log.warn("Failed to send collaborator removed email: {}", e.getMessage());
        }
    }

    private boolean hasPermission(EventDocument.EventCollaborator collaborator, String permission) {
        return switch (permission) {
            case "canUploadMedia" -> Boolean.TRUE.equals(collaborator.getCanUploadMedia());
            case "canReviewMedia" -> Boolean.TRUE.equals(collaborator.getCanReviewMedia());
            case "canReviewAccessRequests" -> Boolean.TRUE.equals(collaborator.getCanReviewAccessRequests());
            case "canDirectUpload" -> Boolean.TRUE.equals(collaborator.getCanDirectUpload());
            case "canDeleteMedia" -> Boolean.TRUE.equals(collaborator.getCanDeleteMedia());
            case "canEditEventDetails" -> Boolean.TRUE.equals(collaborator.getCanEditEventDetails());
            default -> false;
        };
    }

    private void validateOwner(EventDocument event, String ownerUserId) {
        if (!event.getOwnerUserId().equals(ownerUserId)) {
            throw new ForbiddenOperationException("Only event owner can manage collaborators");
        }
    }

    private EventDocument findEvent(String eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
    }

}
