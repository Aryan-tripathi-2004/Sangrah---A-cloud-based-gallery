package com.example.Gallery.api.dto.response;

public record ShareToEventResponse(
        String eventId,
        String mediaId,
        String moderationStatus,
        String message
) {}
