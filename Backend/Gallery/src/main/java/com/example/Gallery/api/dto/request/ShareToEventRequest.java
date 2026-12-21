package com.example.Gallery.api.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ShareToEventRequest(
        @NotBlank(message = "Target eventId is required")
        String eventId
) {}
