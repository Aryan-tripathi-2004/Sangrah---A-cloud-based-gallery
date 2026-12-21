package com.example.Event.api.dto.response;

import com.example.Event.shared.enums.AccessStatus;
import com.example.Event.shared.enums.ActivityVisibility;
import com.example.Event.shared.enums.EventStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * DTO for event response.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "Event details")
public record EventResponse(
        @Schema(description = "Event ID", example = "507f1f77bcf86cd799439011")
        String eventId,
        String id,
        String ownerUserId,
        String ownerDisplayName,
        String ownerUsername,
        String title,
        String description,
        String coverImageId,
        String eventDate,
        EventVisibility visibility,
        Boolean moderationEnabled,
        ActivityVisibility activityVisibility,
        List<CollaboratorResponse> collaborators,
        EventStatus status,
        String createdAt,
        String deletedAt,
        String scheduledPurgeAt,
        Long mediaCount,
        AccessStatus accessStatus,
        Boolean requiresApproval,
        String message,
        Long photoCount,
        Long videoCount
) {
    public EventResponse(
            String eventId,
            String id,
            String ownerUserId,
            String ownerDisplayName,
            String ownerUsername,
            String title,
            String description,
            String coverImageId,
            String eventDate,
            EventVisibility visibility,
            Boolean moderationEnabled,
            ActivityVisibility activityVisibility,
            List<CollaboratorResponse> collaborators,
            EventStatus status,
            String createdAt,
            String deletedAt,
            String scheduledPurgeAt,
            Long mediaCount,
            AccessStatus accessStatus,
            Boolean requiresApproval,
            String message) {
        this(eventId, id, ownerUserId, ownerDisplayName, ownerUsername, title, description, coverImageId,
                eventDate, visibility, moderationEnabled, activityVisibility, collaborators, status,
                createdAt, deletedAt, scheduledPurgeAt, mediaCount, accessStatus, requiresApproval,
                message, null, null);
    }
}
