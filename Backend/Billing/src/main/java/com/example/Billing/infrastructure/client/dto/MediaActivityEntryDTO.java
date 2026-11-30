package com.example.Billing.infrastructure.client.dto;

import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import com.example.Billing.shared.enums.MediaType;
import com.example.Billing.shared.enums.UploaderRole;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.time.Instant;

/**
 * Upload/deletion activity entry projected directly from MediaService's ledger aggregation pipeline.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record MediaActivityEntryDTO(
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
