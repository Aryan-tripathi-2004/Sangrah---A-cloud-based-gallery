package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.client.MediaServiceClient;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.EventStatus;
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
        EventDocument doc = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
        if (doc.getStatus() == EventStatus.DELETED || doc.getDeletedAt() != null) {
            throw new ResourceNotFoundException("Event not found");
        }
        return doc;
    }

    public EventDocument requireEventIncludingDeleted(String eventId) {
        return eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found"));
    }

    public String resolveActorRole(EventDocument event, String userId) {
        if (isOwner(event, userId)) {
            return "OWNER";
        }
        if (isDocumentCollaborator(event, userId)) {
            return "COLLABORATOR";
        }
        return "GUEST";
    }

    public boolean isOwner(EventDocument event, String userId) {
        return event != null && userId != null && !userId.isBlank() && userId.equals(event.getOwnerUserId());
    }

    public boolean isDocumentCollaborator(EventDocument event, String userId) {
        if (event == null || userId == null || userId.isBlank() || event.getCollaborators() == null) {
            return false;
        }
        return event.getCollaborators().stream()
                .anyMatch(collaborator -> userId.equals(collaborator.getUserId()));
    }

    public EventDocument.EventCollaborator getCollaboratorIfExists(EventDocument event, String userId) {
        if (event == null || event.getCollaborators() == null || userId == null || userId.isBlank()) {
            return null;
        }
        return event.getCollaborators().stream()
                .filter(collaborator -> userId.equals(collaborator.getUserId()))
                .findFirst()
                .orElse(null);
    }

    public static boolean isVideoMedia(String mediaType, String mimeType, String fileName) {
        return (mediaType != null && "VIDEO".equalsIgnoreCase(mediaType))
                || (mimeType != null && mimeType.toLowerCase().startsWith("video/"))
                || (fileName != null && fileName.toLowerCase().matches(".*\\.(mp4|webm|mov|ogg|m4v|mkv)$"));
    }

    public boolean detectIsVideo(String mediaType, String mimeType, String fileName) {
        return isVideoMedia(mediaType, mimeType, fileName);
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
}
