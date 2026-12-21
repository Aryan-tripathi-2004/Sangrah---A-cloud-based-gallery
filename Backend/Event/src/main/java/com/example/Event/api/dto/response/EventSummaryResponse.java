package com.example.Event.api.dto.response;

import com.example.Event.shared.enums.EventStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record EventSummaryResponse(
        String eventId,
        String id,
        String ownerUserId,
        String title,
        String description,
        String coverImageId,
        String eventDate,
        EventVisibility visibility,
        Boolean moderationEnabled,
        EventStatus status,
        List<CollaboratorResponse> collaborators,
        String createdAt,
        String deletedAt,
        String scheduledPurgeAt,
        String accessStatus,
        Integer pendingRequestsCount,
        Long mediaCount,
        Long photoCount,
        Long videoCount
) {
    public EventSummaryResponse(
            String eventId,
            String id,
            String ownerUserId,
            String title,
            String description,
            String coverImageId,
            String eventDate,
            EventVisibility visibility,
            Boolean moderationEnabled,
            EventStatus status,
            List<CollaboratorResponse> collaborators,
            String createdAt,
            String deletedAt,
            String scheduledPurgeAt,
            String accessStatus,
            Integer pendingRequestsCount,
            Long mediaCount) {
        this(eventId, id, ownerUserId, title, description, coverImageId, eventDate, visibility,
                moderationEnabled, status, collaborators, createdAt, deletedAt, scheduledPurgeAt,
                accessStatus, pendingRequestsCount, mediaCount, null, null);
    }

    public EventSummaryResponse(
            String eventId,
            String id,
            String ownerUserId,
            String title,
            String description,
            String coverImageId,
            String eventDate,
            EventVisibility visibility,
            Boolean moderationEnabled,
            List<CollaboratorResponse> collaborators,
            String createdAt,
            String accessStatus,
            Integer pendingRequestsCount) {
        this(eventId, id, ownerUserId, title, description, coverImageId, eventDate, visibility,
                moderationEnabled, EventStatus.ACTIVE, collaborators, createdAt, null, null,
                accessStatus, pendingRequestsCount, null, null, null);
    }

    public EventSummaryResponse(
            String eventId,
            String id,
            String ownerUserId,
            String title,
            String description,
            String coverImageId,
            String eventDate,
            EventVisibility visibility,
            Boolean moderationEnabled,
            List<CollaboratorResponse> collaborators,
            String createdAt,
            String accessStatus) {
        this(eventId, id, ownerUserId, title, description, coverImageId, eventDate, visibility,
                moderationEnabled, collaborators, createdAt, accessStatus, null);
    }

    public EventSummaryResponse(
            String eventId,
            String id,
            String ownerUserId,
            String title,
            String description,
            String coverImageId,
            String eventDate,
            EventVisibility visibility,
            Boolean moderationEnabled,
            List<CollaboratorResponse> collaborators,
            String createdAt) {
        this(eventId, id, ownerUserId, title, description, coverImageId, eventDate, visibility,
                moderationEnabled, collaborators, createdAt, null, null);
    }
}
