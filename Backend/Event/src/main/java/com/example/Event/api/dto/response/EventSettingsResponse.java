package com.example.Event.api.dto.response;

import com.example.Event.shared.enums.ActivityVisibility;

public record EventSettingsResponse(
        Boolean moderationEnabled,
        ActivityVisibility activityVisibility
) {
    public EventSettingsResponse(Boolean moderationEnabled) {
        this(moderationEnabled, ActivityVisibility.OWNER_AND_COLLABORATORS);
    }
}
