package com.example.Event.api.dto.request;

import com.example.Event.shared.enums.ActivityVisibility;
import com.example.Event.shared.enums.EventVisibility;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Request to create an event.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Request to create an event")
public record EventRequest(
        @NotBlank(message = "Title is required")
        @Size(min = 1, max = 200, message = "Title must not exceed 200 characters")
        @Schema(description = "Event title", example = "Wedding Album")
        String title,

        @Size(max = 2000, message = "Description must not exceed 2000 characters")
        @Schema(description = "Optional event description")
        String description,

        @Schema(description = "Optional event date in ISO-8601 format", example = "2026-08-15T18:00:00Z")
        String eventDate,

        @Schema(description = "Event visibility", example = "PRIVATE")
        EventVisibility visibility,

        @Schema(description = "When true, restricts uploads to owner/authorized collaborators; when false, allows member uploads for review")
        Boolean moderationEnabled,

        @Schema(description = "Who can view Event Activity feed")
        ActivityVisibility activityVisibility
) {
    public EventRequest(String title, String description, String eventDate, EventVisibility visibility, Boolean moderationEnabled) {
        this(title, description, eventDate, visibility, moderationEnabled, null);
    }

    public EventVisibility resolvedVisibility() {
        return visibility == null ? EventVisibility.PRIVATE : visibility;
    }

    public boolean moderationEnabledOrDefault() {
        return moderationEnabled == null || moderationEnabled;
    }

    public ActivityVisibility resolvedActivityVisibility() {
        return activityVisibility != null ? activityVisibility : ActivityVisibility.OWNER_AND_COLLABORATORS;
    }
}
