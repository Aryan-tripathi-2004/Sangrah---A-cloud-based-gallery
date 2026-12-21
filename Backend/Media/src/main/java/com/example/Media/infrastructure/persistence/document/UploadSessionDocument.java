package com.example.Media.infrastructure.persistence.document;

import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.UploadSessionStatus;
import com.example.Media.shared.enums.UploaderRole;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Tracks multi-chunk resumable uploads up to 10 GB.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "media_upload_sessions")
public class UploadSessionDocument {

    @Id
    private String id;

    @Indexed
    private String userId;

    private MediaDomain domain;
    private String entityRefId;
    private String entityName;
    private ClassificationTag classificationTag;

    private String originalFileName;
    private String declaredMimeType;
    private long declaredSizeBytes;
    private long chunkSizeBytes;
    private int totalChunks;

    @Builder.Default
    private Set<Integer> receivedChunks = new HashSet<>();

    private String tempDirKey;
    private UploadSessionStatus status;
    private String completedMediaId;
    private String batchId;

    @Builder.Default
    private int inFlightChunkUploads = 0;

    private String uploaderUserId;
    private String uploaderName;
    private UploaderRole uploaderRole;
    private List<String> customTags;

    private Instant createdAt;
    private Instant updatedAt;

    @Indexed(expireAfter = "0s")
    private Instant expiresAt;

    @Version
    private Long version;
}
