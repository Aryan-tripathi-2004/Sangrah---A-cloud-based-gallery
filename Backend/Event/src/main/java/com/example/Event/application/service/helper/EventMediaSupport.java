package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

/**
 * Shared domain helper for event ownership/collaborator checks, media type detection,
 * and remote media metadata title resolution used across Event media services.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventMediaSupport {

    private final EventRepository eventRepository;
    private final MediaServiceClient mediaServiceClient;

    public EventDocument requireEvent(String eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }

    public boolean isOwner(EventDocument event, String userId) {
        return userId != null && userId.equals(event.getOwnerUserId());
    }

    public boolean isDocumentCollaborator(EventDocument event, String userId) {
        if (userId == null || event.getCollaborators() == null) {
            return false;
        }
        return event.getCollaborators().stream()
                .anyMatch(collaborator -> userId.equals(collaborator.getUserId()));
    }

    public EventDocument.EventCollaborator getCollaboratorIfExists(EventDocument event, String userId, String userEmail) {
        if (event.getCollaborators() == null) {
            return null;
        }
        return event.getCollaborators().stream()
                .filter(collaborator -> matchesCollaborator(collaborator, userId, userEmail))
                .findFirst()
                .orElse(null);
    }

    public boolean detectIsVideo(String mediaType, String mimeType, String fileName) {
        return (mediaType != null && "VIDEO".equalsIgnoreCase(mediaType))
                || (mimeType != null && mimeType.toLowerCase().startsWith("video/"))
                || (fileName != null && fileName.toLowerCase().matches(".*\\.(mp4|webm|mov|ogg|m4v|mkv)$"));
    }

    public String resolveMediaTitle(String mediaId) {
        try {
            MediaServiceResponse mediaDetails = mediaServiceClient.getMediaDetails(mediaId);
            if (mediaDetails != null && mediaDetails.resolvedTitle() != null && !mediaDetails.resolvedTitle().isBlank()) {
                return mediaDetails.resolvedTitle();
            }
        } catch (Exception e) {
            log.warn("Could not resolve media title for {}: {}", mediaId, e.getMessage());
        }
        return mediaId;
    }

    private boolean matchesCollaborator(EventDocument.EventCollaborator collaborator, String userId, String userEmail) {
        String collaboratorId = collaborator.getUserId();
        if (collaboratorId == null) {
            return false;
        }
        return collaboratorId.equals(userId)
                || (userEmail != null && !userEmail.isBlank() && collaboratorId.equalsIgnoreCase(userEmail));
    }
}
