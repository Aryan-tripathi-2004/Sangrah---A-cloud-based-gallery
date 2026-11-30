package com.example.Media.api.dto.response;

import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.MediaType;
import com.example.Media.shared.enums.UploaderRole;

import java.time.Instant;

/**
 * Flattened MongoDB projection representing an upload or deletion activity event
 * derived from {@code storage_usage_ledger}.
 */
public record MediaActivityEntryProjection(
        String id,
        String domainRefId,
        String action,
        String fileName,
        MediaType mediaType,
        MediaDomain domain,
        ClassificationTag classificationTag,
        String category,
        String entityRefId,
        String entityName,
        String actorUserId,
        String actorName,
        UploaderRole role,
        Long sizeDeltaBytes,
        Instant timestamp,
        Instant permanentlyDeletedAt
) {}
