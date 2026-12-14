package com.example.Event.api.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Bounded bulk selection request for event media operations (delete or ZIP download).
 */
public record BulkEventMediaRequest(
        @NotEmpty(message = "At least one mediaId is required")
        @Size(max = 100, message = "Cannot select more than 100 media items per request")
        List<String> mediaIds
) {}
