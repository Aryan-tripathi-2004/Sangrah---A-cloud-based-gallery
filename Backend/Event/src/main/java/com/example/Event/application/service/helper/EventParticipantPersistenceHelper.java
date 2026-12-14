package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.exception.ForbiddenOperationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/**
 * Isolates local MongoDB mutations for participant removal inside a short transaction
 * so no remote Auth lookups or activity logging run while a DB transaction is open.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventParticipantPersistenceHelper {

    private final EventRepository eventRepository;
    private final EventAccessRequestRepository accessRequestRepository;

    @Transactional
    public RemovedParticipantContext revokeAccessAndRemoveCollaborator(
            String eventId, String participantUserId, String requesterUserId) {
        EventDocument event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found: " + eventId));

        if (!requesterUserId.equals(event.getOwnerUserId())) {
            throw new ForbiddenOperationException("Only the event owner can remove participants");
        }

        boolean accessRevoked = false;
        Instant now = Instant.now();
        var accessRequestOpt = accessRequestRepository.findByEventIdAndRequesterUserId(eventId, participantUserId);
        if (accessRequestOpt.isPresent()) {
            var accessRequest = accessRequestOpt.get();
            accessRequest.setStatus(ApprovalStatus.REVOKED);
            accessRequest.setRevokedAt(now);
            accessRequest.setRevokedByUserId(requesterUserId);
            accessRequest.setAccessExpiresAt(now);
            accessRequest.setUpdatedAt(now);
            accessRequestRepository.save(accessRequest);
            accessRevoked = true;
            log.info("Access request revoked for user {} in event {}", participantUserId, eventId);
        }

        boolean collaboratorRemoved = false;
        if (event.getCollaborators() != null) {
            collaboratorRemoved = event.getCollaborators().removeIf(
                    c -> participantUserId.equals(c.getUserId()));
            if (collaboratorRemoved) {
                eventRepository.save(event);
                log.info("Removed user {} from collaborator list in event {}", participantUserId, eventId);
            }
        }

        return new RemovedParticipantContext(
                event.getTitle() != null ? event.getTitle() : "Event",
                event.getOwnerUserId(),
                accessRevoked,
                collaboratorRemoved
        );
    }

    public record RemovedParticipantContext(
            String eventTitle,
            String ownerUserId,
            boolean accessRevoked,
            boolean collaboratorRemoved
    ) {}
}
