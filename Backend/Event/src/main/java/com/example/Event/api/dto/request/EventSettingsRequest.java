package com.example.Event.api.dto.request;

import com.example.Event.shared.enums.ActivityVisibility;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;

@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Request to update event settings")
public record EventSettingsRequest(
        Boolean moderationEnabled,
        ActivityVisibility activityVisibility
) {
    public EventSettingsRequest(Boolean moderationEnabled) {
        this(moderationEnabled, null);
    }
}
