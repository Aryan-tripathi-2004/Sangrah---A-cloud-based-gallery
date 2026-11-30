package com.example.Media.api.dto.response;

import java.time.Instant;

public record MediaTagResponse(
        String id,
        String userId,
        String name,
        String color,
        Instant createdAt
) {}
