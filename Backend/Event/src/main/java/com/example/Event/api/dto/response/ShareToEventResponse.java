package com.example.Event.api.dto.response;

public record ShareToEventResponse(
        String eventId,
        String mediaId,
        String moderationStatus,
        String message
) {}
