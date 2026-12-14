package com.example.Media.infrastructure.persistence.document;

import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.MediaType;
import com.example.Media.shared.enums.UploaderRole;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.CompoundIndexes;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * MongoDB document representing a stored media asset.
 *
 * <p>Design notes:
 * <ul>
 *   <li>{@code @Data} is intentionally replaced by granular Lombok annotations to prevent
 *       accidental generation of a mutable {@code equals}/{@code hashCode} contract on a
 *       persistence entity whose identity is defined by its {@code @Id}.</li>
 *   <li>{@code @Version} enables MongoDB optimistic locking. Any concurrent write that
 *       presents a stale version will be rejected with an
 *       {@link org.springframework.dao.OptimisticLockingFailureException}, which is then
 *       handled centrally by {@code GlobalExceptionHandler}.</li>
 *   <li>{@code domain} is typed as {@link MediaDomain} to cure primitive obsession.
 *       Spring Data MongoDB serialises the enum to its {@link Enum#name()} string, so
 *       existing documents ("GALLERY", "EVENTS", etc.) are fully backward-compatible.</li>
 * </ul>
 * </p>
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "media")
@CompoundIndexes({
    @CompoundIndex(name = "user_active_idx", def = "{'userId': 1, 'deletedAt': 1}"),
    @CompoundIndex(name = "gc_deleted_storage_idx", def = "{'deletedAt': 1, 'storageKey': 1}"),
    @CompoundIndex(name = "media_dedup_idx", def = "{'userId': 1, 'domain': 1, 'entityRefId': 1, 'checksumSha256': 1, 'deletedAt': 1}")
})
public class MediaDocument {

    @Id
    private String id;

    @Indexed
    private String userId;

    /** Business domain that owns this asset. Stored as enum name string in MongoDB. */
    private MediaDomain domain;

    private String entityRefId;

    private String fileName;

    private String originalFileName;

    private String mimeType;

    private String contentType;

    private Long sizeBytes;

    private String storageKey;

    private String storageProvider;

    private String checksumSha256;

    private Map<String, Object> metadata;

    private Instant uploadedAt;

    private Instant createdAt;

    private Instant updatedAt;

    @Indexed
    private Instant deletedAt;

    private MediaType mediaType;

    private ClassificationTag classificationTag;

    private String entityName;

    private String uploaderUserId;

    private String uploaderName;

    private UploaderRole uploaderRole;

    private String deletedByUserId;

    private String deletedByName;

    private Instant permanentlyDeletedAt;

    @Indexed
    private List<String> customTags;

    private String batchId;

    /**
     * Optimistic locking version field managed by Spring Data MongoDB.
     * Automatically incremented on every successful save.
     */
    @Version
    private Long version;

    // Helper method to check if media is active (not deleted)
    public boolean isActive() {
        return deletedAt == null;
    }

    public boolean isDeleted() {
        return deletedAt != null;
    }

    public boolean isPermanentlyDeleted() {
        return permanentlyDeletedAt != null;
    }

    public boolean isInRecycleBin() {
        return deletedAt != null && permanentlyDeletedAt == null && storageKey != null;
    }
}
