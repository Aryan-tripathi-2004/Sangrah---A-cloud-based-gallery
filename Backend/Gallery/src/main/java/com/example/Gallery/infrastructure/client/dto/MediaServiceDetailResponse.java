package com.example.Gallery.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

@JsonIgnoreProperties(ignoreUnknown = true)
public record MediaServiceDetailResponse(
        String id,
        String userId,
        String originalFileName,
        String mimeType,
        long sizeBytes,
        String checksumSha256,
        String domain,
        String status,
        Instant uploadedAt
) {}
