package com.example.Event.infrastructure.persistence.document;

import com.example.Event.shared.enums.ActivityVisibility;
import com.example.Event.shared.enums.EventStatus;
import com.example.Event.shared.enums.EventVisibility;
import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("events")
public class EventDocument {
    @Id
    private String id;
    @Version
    private Long version;
    private String ownerUserId;
    private String title;
    private String description;
    private Instant eventDate;
    private EventVisibility visibility;
    private boolean moderationEnabled;
    @Builder.Default
    private ActivityVisibility activityVisibility = ActivityVisibility.OWNER_AND_COLLABORATORS;
    private EventStatus status;
    private String coverImageId;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
    private Instant scheduledPurgeAt;
    private String deletedByUserId;

    private List<EventCollaborator> collaborators;

    public ActivityVisibility resolvedActivityVisibility() {
        return activityVisibility != null ? activityVisibility : ActivityVisibility.OWNER_AND_COLLABORATORS;
    }



    // Inner class for collaborator with granular permissions
    @Getter
    @Setter
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class EventCollaborator {
        private String userId;                      // User's ID
        private Boolean canUploadMedia;             // Can upload media (subject to moderation)
        private Boolean canReviewMedia;             // Can approve/reject pending media
        private Boolean canReviewAccessRequests;    // Can approve/reject access requests
        private Boolean canDirectUpload;            // NEW: Can bypass moderation (direct upload)
        private Boolean canDeleteMedia;             // NEW: Can delete media from event
        private Boolean canEditEventDetails;        // NEW: Can edit event details
        private Instant addedAt;
        private String addedByUserId;               // Who added this collaborator (owner)

    }
}
