package com.example.Event.api.dto.response;

import com.example.Event.shared.enums.EventVisibility;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record UserEventMediaItemResponse(
        String id,
        String mediaId,
        String eventId,
        String eventTitle,
        EventVisibility eventVisibility,
        String uploaderId,
        String fileName,
        String mimeType,
        String mediaType,
        Long sizeBytes,
        String uploadedAt
) {
}
