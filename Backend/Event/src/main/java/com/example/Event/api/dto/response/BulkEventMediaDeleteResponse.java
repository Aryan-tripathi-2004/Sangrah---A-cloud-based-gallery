package com.example.Event.api.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * Result summary returned after bulk deleting selected event media items.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record BulkEventMediaDeleteResponse(
        int deletedCount,
        List<String> deletedMediaIds,
        String message
) {}
