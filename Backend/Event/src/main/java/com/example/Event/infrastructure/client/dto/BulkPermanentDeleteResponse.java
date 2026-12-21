package com.example.Event.infrastructure.client.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record BulkPermanentDeleteResponse(
        List<String> deletedIds,
        List<String> failedIds,
        String status,
        String message
) {
}
