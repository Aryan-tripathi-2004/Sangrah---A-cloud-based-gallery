package com.example.Event.api.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

/**
 * Bounded batch request mapping Event media IDs to their owning event IDs.
 */
public record MediaEventLookupRequest(
        @NotEmpty(message = "mediaIds must not be empty")
        @Size(max = 500, message = "mediaIds batch must not exceed 500 items")
        List<@NotBlank String> mediaIds
) {}
