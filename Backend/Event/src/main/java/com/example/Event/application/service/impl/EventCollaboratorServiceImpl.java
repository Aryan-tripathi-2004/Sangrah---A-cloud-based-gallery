package com.example.Event.application.service.impl;

import com.example.Event.api.dto.request.AddCollaboratorRequest;
import com.example.Event.api.dto.request.CollaboratorPermissionsRequest;
import com.example.Event.api.dto.request.UpdateCollaboratorPermissionsRequest;
import com.example.Event.api.dto.response.CollaboratorMutationResponse;
import com.example.Event.api.dto.response.CollaboratorResponse;
import com.example.Event.api.dto.response.CollaboratorsResponse;
import com.example.Event.api.dto.response.MessageResponse;
import com.example.Event.application.service.helper.EventCollaboratorPersistenceHelper;
import com.example.Event.application.service.interfaces.IEmailNotificationService;
import com.example.Event.application.service.interfaces.IEventActivityLogService;
import com.example.Event.application.service.interfaces.IEventCollaboratorService;
import com.example.Event.infrastructure.client.NotificationIntegrationService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.mapper.EventCollaboratorMapper;
import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class EventCollaboratorServiceImpl implements IEventCollaboratorService {

    private static final UserIntegrationService.UserProfile FALLBACK_PROFILE =
            new UserIntegrationService.UserProfile("unknown", "User", null, null, null);

    private final EventRepository eventRepository;
    private final EventCollaboratorPersistenceHelper persistenceHelper;
    private final NotificationIntegrationService notificationIntegrationService;
    private final IEmailNotificationService emailNotificationService;
    private final UserIntegrationService userIntegrationService;
    private final EventCollaboratorMapper collaboratorMapper;
    private final IEventActivityLogService activityLogService;

    @Override
    public CollaboratorMutationResponse addCollaborator(
            String eventId,
            AddCollaboratorRequest request,
            String userId) {
        String collaboratorId = resolveCollaboratorUserId(request.userEmail());
        CollaboratorPermissionsRequest permissions = request.resolvedPermissions();

        EventCollaboratorPersistenceHelper.CollaboratorWriteResult result = persistenceHelper.addCollaborator(
                eventId,
                collaboratorId,
                permissions.uploadMediaOrFalse(),
                permissions.reviewMediaOrFalse(),
                permissions.reviewAccessRequestsOrFalse(),
                permissions.directUploadOrFalse(),
                permissions.deleteMediaOrFalse(),
                permissions.editEventDetailsOrFalse(),
                userId);

        Map<String, UserIntegrationService.UserProfile> profiles = fetchPairProfiles(userId, collaboratorId);
        UserIntegrationService.UserProfile ownerProfile = profiles.getOrDefault(userId, FALLBACK_PROFILE);
        UserIntegrationService.UserProfile collaboratorProfile = profiles.getOrDefault(collaboratorId, FALLBACK_PROFILE);

        notifyCollaboratorAdded(result, collaboratorId, ownerProfile, collaboratorProfile, request.userEmail());
        logOwnerActivity(result.eventId(), result.eventTitle(), result.ownerUserId(), userId,
                ownerProfile.displayName(), "COLLABORATOR_ADDED",
                "Added collaborator: " + collaboratorProfile.displayName());

        String resolvedEmail = hasText(request.userEmail()) ? request.userEmail() : collaboratorProfile.email();
        return collaboratorMapper.toMutationResponse(
                collaboratorMapper.toResponse(
                        result.collaborator(), resolvedEmail, collaboratorProfile.displayName(), collaboratorProfile.avatarUrl()),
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

        List<EventDocument.EventCollaborator> docs = event.getCollaborators() != null
                ? event.getCollaborators()
                : Collections.emptyList();
        Set<String> collaboratorIds = new LinkedHashSet<>();
        for (EventDocument.EventCollaborator doc : docs) {
            if (hasText(doc.getUserId())) {
                collaboratorIds.add(doc.getUserId());
            } else {
                log.warn("Found collaborator with empty userId in event {}", eventId);
            }
        }
        Map<String, UserIntegrationService.UserProfile> profiles =
                collaboratorIds.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(collaboratorIds);

        List<CollaboratorResponse> collaborators = new ArrayList<>(collaboratorIds.size());
        for (EventDocument.EventCollaborator doc : docs) {
            if (!hasText(doc.getUserId())) {
                continue;
            }
            UserIntegrationService.UserProfile profile = profiles.getOrDefault(doc.getUserId(), FALLBACK_PROFILE);
            collaborators.add(collaboratorMapper.toResponse(
                    doc, profile.email(), profile.displayName(), profile.avatarUrl()));
        }
        return collaboratorMapper.toCollaboratorsResponse(eventId, collaborators);
    }

    @Override
    public MessageResponse removeCollaborator(
            String eventId,
            String collaboratorUserId,
            String userId) {
        if (!hasText(collaboratorUserId) || "null".equals(collaboratorUserId)) {
            throw new DomainValidationException("Invalid collaborator ID. Cannot remove corrupted entries.");
        }

        EventCollaboratorPersistenceHelper.CollaboratorRemovalResult result =
                persistenceHelper.removeCollaborator(eventId, collaboratorUserId, userId);

        Map<String, UserIntegrationService.UserProfile> profiles = fetchPairProfiles(userId, collaboratorUserId);
        UserIntegrationService.UserProfile ownerProfile = profiles.getOrDefault(userId, FALLBACK_PROFILE);
        UserIntegrationService.UserProfile collaboratorProfile = profiles.getOrDefault(collaboratorUserId, FALLBACK_PROFILE);

        notifyCollaboratorRemoved(collaboratorUserId, result.eventId(), result.eventTitle(), collaboratorProfile.email());
        logOwnerActivity(result.eventId(), result.eventTitle(), result.ownerUserId(), userId,
                ownerProfile.displayName(), "COLLABORATOR_REMOVED",
                "Removed collaborator: " + collaboratorProfile.displayName());

        return collaboratorMapper.toMessageResponse("Collaborator removed successfully");
    }

    @Override
    public CollaboratorMutationResponse updateCollaboratorPermissions(
            String eventId,
            String collaboratorUserId,
            UpdateCollaboratorPermissionsRequest request,
            String userId) {
        CollaboratorPermissionsRequest permissions = request.permissions();

        EventCollaboratorPersistenceHelper.CollaboratorWriteResult result =
                persistenceHelper.updateCollaboratorPermissions(
                        eventId,
                        collaboratorUserId,
                        permissions.canUploadMedia(),
                        permissions.canReviewMedia(),
                        permissions.canReviewAccessRequests(),
                        permissions.canDirectUpload(),
                        permissions.canDeleteMedia(),
                        permissions.canEditEventDetails(),
                        userId);

        Map<String, UserIntegrationService.UserProfile> profiles = fetchPairProfiles(userId, collaboratorUserId);
        UserIntegrationService.UserProfile ownerProfile = profiles.getOrDefault(userId, FALLBACK_PROFILE);
        UserIntegrationService.UserProfile collaboratorProfile = profiles.getOrDefault(collaboratorUserId, FALLBACK_PROFILE);

        logOwnerActivity(result.eventId(), result.eventTitle(), result.ownerUserId(), userId,
                ownerProfile.displayName(), "PERMISSIONS_UPDATED",
                "Updated permissions for collaborator: " + collaboratorProfile.displayName());

        return collaboratorMapper.toMutationResponse(
                collaboratorMapper.toResponse(
                        result.collaborator(),
                        collaboratorProfile.email(),
                        collaboratorProfile.displayName(),
                        collaboratorProfile.avatarUrl()),
                "Collaborator permissions updated successfully");
    }

    @Override
    public boolean hasPermission(String eventId, String userId, String permission) {
        EventDocument event = findEvent(eventId);
        if (!hasText(userId)) {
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
        if (!hasText(userId)) {
            return false;
        }
        EventDocument event = findEvent(eventId);
        if (event.getCollaborators() == null) {
            return false;
        }
        return event.getCollaborators().stream()
                .anyMatch(collaborator -> userId.equals(collaborator.getUserId()));
    }

    private Map<String, UserIntegrationService.UserProfile> fetchPairProfiles(String firstId, String secondId) {
        Set<String> ids = new LinkedHashSet<>();
        if (hasText(firstId)) ids.add(firstId);
        if (hasText(secondId)) ids.add(secondId);
        return ids.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(ids);
    }

    private void logOwnerActivity(
            String eventId,
            String eventTitle,
            String ownerUserId,
            String actorUserId,
            String actorName,
            String actionType,
            String details) {
        activityLogService.logActivity(EventActivityLogDocument.builder()
                .eventId(eventId)
                .eventTitle(eventTitle)
                .ownerUserId(ownerUserId)
                .actorUserId(actorUserId)
                .actorName(actorName)
                .actorRole("OWNER")
                .actionType(actionType)
                .details(details)
                .timestamp(Instant.now())
                .build());
    }

    private String resolveCollaboratorUserId(String userEmail) {
        try {
            String collaboratorId = userIntegrationService.getUserIdByEmail(userEmail);
            if (!hasText(collaboratorId)) {
                throw new DomainValidationException("User ID not found for email: " + userEmail);
            }
            return collaboratorId;
        } catch (DomainValidationException e) {
            throw e;
        } catch (Exception e) {
            throw new DomainValidationException("Failed to find user: " + e.getMessage(), e);
        }
    }

    private void notifyCollaboratorAdded(
            EventCollaboratorPersistenceHelper.CollaboratorWriteResult result,
            String collaboratorId,
            UserIntegrationService.UserProfile ownerProfile,
            UserIntegrationService.UserProfile collaboratorProfile,
            String fallbackEmail) {
        try {
            notificationIntegrationService.notifyCollaboratorAdded(
                    collaboratorId,
                    result.eventId(),
                    result.eventTitle(),
                    ownerProfile.email());
        } catch (Exception e) {
            log.warn("Failed to send collaborator added notification: {}", e.getMessage());
        }

        try {
            String email = hasText(collaboratorProfile.email()) ? collaboratorProfile.email() : fallbackEmail;
            emailNotificationService.sendCollaboratorAddedEmail(email, result.eventTitle(), ownerProfile.displayName());
        } catch (Exception e) {
            log.warn("Failed to send collaborator added email: {}", e.getMessage());
        }
    }

    private void notifyCollaboratorRemoved(
            String collaboratorId, String eventId, String eventTitle, String collaboratorEmail) {
        try {
            notificationIntegrationService.notifyCollaboratorRemoved(collaboratorId, eventId, eventTitle);
        } catch (Exception e) {
            log.warn("Failed to send collaborator removed notification: {}", e.getMessage());
        }

        try {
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

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private EventDocument findEvent(String eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
    }
}
