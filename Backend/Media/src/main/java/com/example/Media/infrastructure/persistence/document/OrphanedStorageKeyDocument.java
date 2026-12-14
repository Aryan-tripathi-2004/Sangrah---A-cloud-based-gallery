package com.example.Media.infrastructure.persistence.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Durable reconciliation record for storage keys whose persistence failed and whose
 * immediate physical deletion also failed (unreachable by MediaDocument-based GC).
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("orphaned_storage_keys")
public class OrphanedStorageKeyDocument {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RESOLVED = "RESOLVED";

    @Id
    private String id;

    @Indexed(unique = true)
    private String storageKey;

    private String userId;
    private String reason;

    @Builder.Default
    private String status = STATUS_PENDING;

    @Builder.Default
    private int attemptCount = 0;

    private String lastError;

    @Indexed
    private Instant nextRetryAt;

    private Instant createdAt;
    private Instant updatedAt;
}
