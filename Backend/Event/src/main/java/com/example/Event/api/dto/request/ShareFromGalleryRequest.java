package com.example.Event.api.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ShareFromGalleryRequest(
        @NotBlank String sourceMediaId,
        @NotBlank String userId,
        String originalFileName,
        String mimeType,
        long sizeBytes
) {}
