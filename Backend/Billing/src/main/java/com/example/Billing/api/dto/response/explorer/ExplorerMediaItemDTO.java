package com.example.Billing.api.dto.response.explorer;

import lombok.Builder;

import java.time.Instant;
import java.util.List;

@Builder
public record ExplorerMediaItemDTO(
        String id,
        String fileName,
        String mediaType,
        String classificationTag,
        String domain,
        String originalLocation,
        Long sizeBytes,
        String uploaderUserId,
        String uploaderName,
        String uploaderRole,
        String uploaderAvatarUrl,
        String deletedByUserId,
        String deletedByName,
        String deletedByAvatarUrl,
        Instant deletedAt,
        Instant uploadedAt,
        Boolean canRestore,
        Boolean canPermanentlyDelete,
        Boolean permanentlyDeleted,
        Instant permanentlyDeletedAt,
        List<String> customTags,
        String mimeType,
        String entityRefId,
        String entityName
) {}
