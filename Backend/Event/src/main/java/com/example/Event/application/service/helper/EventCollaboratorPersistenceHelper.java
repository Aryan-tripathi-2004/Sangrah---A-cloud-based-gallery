package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Optional;

/**
 * Isolates local MongoDB mutations for event collaborators in short transactions so
 * remote Auth, Email, Notification, and ActivityLog calls never execute inside a DB transaction.
 */
@Component
@RequiredArgsConstructor
public class EventCollaboratorPersistenceHelper {

    private final EventRepository eventRepository;

    @Transactional
    public CollaboratorWriteResult addCollaborator(
            String eventId,
            String collaboratorId,
            Boolean canUploadMedia,
            Boolean canReviewMedia,
            Boolean canReviewAccessRequests,
            Boolean canDirectUpload,
            Boolean canDeleteMedia,
            Boolean canEditEventDetails,
            String ownerUserId) {
        EventDocument event = findAndValidateOwner(eventId, ownerUserId);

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

        return new CollaboratorWriteResult(
                event.getId(),
                event.getTitle() != null ? event.getTitle() : "Event",
                event.getOwnerUserId(),
                newCollaborator);
    }

    @Transactional
    public CollaboratorRemovalResult removeCollaborator(
            String eventId, String collaboratorId, String ownerUserId) {
        EventDocument event = findAndValidateOwner(eventId, ownerUserId);
        if (event.getCollaborators() != null) {
            event.getCollaborators().removeIf(collaborator ->
                    collaborator.getUserId() == null || collaboratorId.equals(collaborator.getUserId()));
            eventRepository.save(event);
        }
        return new CollaboratorRemovalResult(
                event.getId(),
                event.getTitle() != null ? event.getTitle() : "Event",
                event.getOwnerUserId());
    }

    @Transactional
    public CollaboratorWriteResult updateCollaboratorPermissions(
            String eventId,
            String collaboratorId,
            Boolean canUploadMedia,
            Boolean canReviewMedia,
            Boolean canReviewAccessRequests,
            Boolean canDirectUpload,
            Boolean canDeleteMedia,
            Boolean canEditEventDetails,
            String ownerUserId) {
        EventDocument event = findAndValidateOwner(eventId, ownerUserId);

        Optional<EventDocument.EventCollaborator> collaborator = event.getCollaborators() == null
                ? Optional.empty()
                : event.getCollaborators().stream()
                        .filter(candidate -> collaboratorId.equals(candidate.getUserId()))
                        .findFirst();

        if (collaborator.isEmpty()) {
            throw new ResourceNotFoundException("Collaborator not found: " + collaboratorId);
        }

        EventDocument.EventCollaborator updated = collaborator.get();
        if (canUploadMedia != null) updated.setCanUploadMedia(canUploadMedia);
        if (canReviewMedia != null) updated.setCanReviewMedia(canReviewMedia);
        if (canReviewAccessRequests != null) updated.setCanReviewAccessRequests(canReviewAccessRequests);
        if (canDirectUpload != null) updated.setCanDirectUpload(canDirectUpload);
        if (canDeleteMedia != null) updated.setCanDeleteMedia(canDeleteMedia);
        if (canEditEventDetails != null) updated.setCanEditEventDetails(canEditEventDetails);

        eventRepository.save(event);
        return new CollaboratorWriteResult(
                event.getId(),
                event.getTitle() != null ? event.getTitle() : "Event",
                event.getOwnerUserId(),
                updated);
    }

    private EventDocument findAndValidateOwner(String eventId, String ownerUserId) {
        EventDocument event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));
        if (!event.getOwnerUserId().equals(ownerUserId)) {
            throw new ForbiddenOperationException("Only event owner can manage collaborators");
        }
        return event;
    }

    public record CollaboratorWriteResult(
            String eventId,
            String eventTitle,
            String ownerUserId,
            EventDocument.EventCollaborator collaborator
    ) {}

    public record CollaboratorRemovalResult(
            String eventId,
            String eventTitle,
            String ownerUserId
    ) {}
}
