package com.example.Event.api.dto.response;

import java.time.Instant;
import java.util.List;

public record RequestsHubResponses() {

    public record Summary(
            long pendingAccessCount,
            long pendingMediaCount,
            long totalPending,
            long processedCount
    ) {}

    public record PendingAccessItem(
            String requestId,
            String eventId,
            String eventTitle,
            String requesterUserId,
            String requesterName,
            String requesterEmail,
            String requesterUsername,
            String requesterAvatarUrl,
            String message,
            Instant requestedAt
    ) {}

    public record PendingMediaItem(
            String mediaId,
            String fileName,
            String mimeType,
            String mediaType,
            Instant uploadedAt
    ) {}

    public record PendingMediaUploaderGroup(
            String eventId,
            String eventTitle,
            String uploaderUserId,
            String uploaderName,
            String uploaderAvatarUrl,
            int count,
            List<PendingMediaItem> items
    ) {}

    public record ProcessedItem(
            String id,
            String kind,
            String eventId,
            String eventTitle,
            String targetUserId,
            String targetUserName,
            String fileName,
            String status,
            String rejectionReason,
            Instant decidedAt,
            String decidedByUserId
    ) {}
}
