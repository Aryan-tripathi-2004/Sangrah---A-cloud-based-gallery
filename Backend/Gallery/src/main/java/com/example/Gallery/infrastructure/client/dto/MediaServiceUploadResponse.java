package com.example.Gallery.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MediaServiceUploadResponse(
        String id,
        String checksumSha256,
        String originalFileName,
        String mimeType,
        long sizeBytes,
        String domain,
        Instant uploadedAt
) {}
