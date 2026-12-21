package com.example.Gallery.api.dto.request;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record BulkMediaActionRequest(
        @NotEmpty(message = "At least one mediaId is required")
        List<String> mediaIds,
        Boolean isFavorite
) {}
