package com.example.Media.api.dto.response;

import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.MediaType;
import com.example.Media.shared.enums.UploaderRole;
import lombok.Builder;

import java.time.Instant;
import java.util.List;

@Builder
public record StorageUsageLedgerResponse(
        String id,
        String userId,
        MediaDomain domain,
        String domainRefId,
        Long sizeBytes,
        Instant startAt,
        Instant endAt,
        MediaType mediaType,
        ClassificationTag classificationTag,
        String entityRefId,
        String entityName,
        String fileName,
        String mimeType,
        String uploaderUserId,
        String uploaderName,
        UploaderRole uploaderRole,
        String deletedByUserId,
        String deletedByName,
        Instant permanentlyDeletedAt,
        List<String> customTags,
        String sourceService,
        Instant createdAt,
        String mediaId,
        Instant recordedAt,
        Instant deletedAt
) {
    public StorageUsageLedgerResponse(
            String id,
            String userId,
            MediaDomain domain,
            String domainRefId,
            Long sizeBytes,
            Instant startAt,
            Instant endAt,
            String sourceService,
            Instant createdAt) {
        this(id, userId, domain, domainRefId, sizeBytes, startAt, endAt,
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                sourceService, createdAt, domainRefId, startAt, endAt);
    }
}
