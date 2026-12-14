package com.example.Event.api.dto.request;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record EventChunkUploadInitRequest(
        @NotBlank(message = "Original file name is required")
        String originalFileName,
        String declaredMimeType,
        @Min(value = 1, message = "File size must be positive")
        long declaredSizeBytes
) {}
