package com.example.Media.api.dto.response;

import java.util.List;

/**
 * Outcome of a bulk permanent delete operation reporting accepted IDs and failed IDs individually.
 */
public record BulkPermanentDeleteResponse(
        List<String> deletedIds,
        List<String> failedIds,
        String status,
        String message
) {
}
