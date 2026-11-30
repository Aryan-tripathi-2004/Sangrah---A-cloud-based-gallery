package com.example.Event.infrastructure.persistence.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * Audit log recording operational events, permissions, and media lifecycle changes within an event.
 */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Document(collection = "event_activity_logs")
@CompoundIndex(name = "owner_time_idx", def = "{'ownerUserId': 1, 'timestamp': -1}")
@CompoundIndex(name = "event_time_idx", def = "{'eventId': 1, 'timestamp': -1}")
public class EventActivityLogDocument {

    @Id
    private String id;

    @Indexed
    private String eventId;

    private String eventTitle;

    @Indexed
    private String ownerUserId;

    private String actorUserId;

    private String actorName;

    private String actorRole; // "OWNER", "COLLABORATOR", "GUEST"

    private String actionType; // "EVENT_CREATED", "EVENT_UPDATED", "COLLABORATOR_ADDED", "COLLABORATOR_REMOVED",
                               // "PERMISSIONS_UPDATED", "GUEST_ADDED", "GUEST_REMOVED", "MEDIA_UPLOADED",
                               // "MEDIA_APPROVED", "MEDIA_REJECTED", "MEDIA_DELETED", "COVER_UPLOADED", "COVER_DELETED"

    private String details;

    private String mediaId;

    private String fileName;

    private String mediaType; // "IMAGE", "VIDEO"

    private Long sizeBytes;

    private Long signedSizeDeltaBytes; // positive for upload, negative for delete

    @Indexed
    private Instant timestamp;

    @Version
    private Long version;
}
