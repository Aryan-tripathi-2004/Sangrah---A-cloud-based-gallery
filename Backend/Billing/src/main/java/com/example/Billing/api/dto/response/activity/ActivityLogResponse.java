package com.example.Billing.api.dto.response.activity;

import lombok.Builder;

import java.time.Instant;
import java.util.List;

@Builder
public record ActivityLogResponse(
        ActivityLogSummaryDTO summary,
        List<ActivityLogItemDTO> logs,
        List<ActorFilterOptionDTO> actors,
        int totalPages,
        long totalElements,
        int currentPage,
        int pageSize,
        boolean hasMore
) {
    @Builder
    public record ActorFilterOptionDTO(
            String userId,
            String displayName
    ) {}

    @Builder
    public record ActivityLogSummaryDTO(
            Integer totalUploadsCount,
            Long totalUploadsBytes,
            Integer totalDeletionsCount,
            Long totalDeletionsFreedBytes,
            Long storageChangeBytes,
            Integer totalActionsCount,
            Integer galleryFilesCount,
            Long galleryFilesBytes,
            Integer eventsActivitiesCount,
            Long eventsTotalBytes,
            Integer profilePicturesCount,
            Long profilePicturesBytes,
            Integer coverActivitiesCount,
            Long coverActivitiesBytes
    ) {}

    @Builder
    public record ActivityLogItemDTO(
            String id,
            String action,
            String fileName,
            String mediaType,
            String category,
            String classificationTag,
            String eventOrAlbum,
            String role,
            Long sizeDeltaBytes,
            Long storageChangeBytes,
            Instant timestamp,
            String actorUserId,
            String actorName,
            String actorAvatarUrl,
            String mediaId,
            List<String> mediaPreviewIds,
            Integer mediaAffectedCount,
            String details
    ) {}
}
