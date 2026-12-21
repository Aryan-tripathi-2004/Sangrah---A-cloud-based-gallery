package com.example.Event.api.dto.request;

import com.example.Event.shared.enums.ApprovalStatus;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

public record BulkMediaModerationRequest(
        @NotEmpty(message = "At least one mediaId is required")
        List<String> mediaIds,
        @NotNull(message = "Moderation status is required")
        ApprovalStatus status,
        String rejectionNote
) {}
