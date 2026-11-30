package com.example.Billing.api.dto.response;

import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import com.example.Billing.shared.enums.MediaType;
import com.example.Billing.shared.enums.UploaderRole;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Builder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

/**
 * DTO for Storage Usage Ledger data received from Media / Gallery / Event service
 * via Feign client or internal queries.
 */
@Builder
@JsonIgnoreProperties(ignoreUnknown = true)
public record StorageUsageLedgerDTO(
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
    Instant createdAt
) {
    public boolean isActive() {
        return endAt == null;
    }

    public long getDaysActive() {
        Instant effectiveEnd = endAt != null ? endAt : Instant.now();
        return ChronoUnit.DAYS.between(startAt != null ? startAt : Instant.now(), effectiveEnd) + 1;
    }

    public double getBytesDays() {
        return (sizeBytes != null ? sizeBytes : 0L) * getDaysActive();
    }
}
