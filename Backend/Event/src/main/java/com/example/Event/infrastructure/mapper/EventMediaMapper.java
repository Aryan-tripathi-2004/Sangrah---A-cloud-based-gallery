package com.example.Event.infrastructure.mapper;

import com.example.Event.api.dto.response.EventMediaCollectionResponse;
import com.example.Event.api.dto.response.EventMediaDetailResponse;
import com.example.Event.api.dto.response.EventMediaFileResponse;
import com.example.Event.api.dto.response.EventMediaItemResponse;
import com.example.Event.api.dto.response.EventMediaModerationResponse;
import com.example.Event.api.dto.response.EventMediaUploadResponse;
import com.example.Event.api.dto.response.MessageResponse;
import com.example.Event.infrastructure.client.dto.MediaServiceResponse;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.shared.enums.ApprovalStatus;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.util.List;

@Mapper(
    componentModel = MappingConstants.ComponentModel.SPRING,
    injectionStrategy = InjectionStrategy.CONSTRUCTOR,
    unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface EventMediaMapper {

    default EventMediaFileResponse toFileResponse(byte[] fileBytes, MediaType contentType) {
        return new EventMediaFileResponse(new ByteArrayResource(fileBytes), contentType);
    }

    EventMediaUploadResponse toUploadResponse(String mediaId, ApprovalStatus moderationStatus, String message);

    default EventMediaCollectionResponse toCollectionResponse(
            String eventId,
            List<EventMediaItemResponse> media,
            String message) {
        return new EventMediaCollectionResponse(eventId, media, message);
    }

    default EventMediaCollectionResponse toCollectionResponse(
            String eventId,
            List<EventMediaItemResponse> media,
            String message,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean hasMore) {
        return new EventMediaCollectionResponse(eventId, media, message, page, size, totalElements, totalPages, hasMore);
    }

    default EventMediaCollectionResponse toCollectionResponse(
            String eventId,
            List<EventMediaItemResponse> media,
            String message,
            int page,
            int size,
            long totalElements,
            int totalPages,
            boolean hasMore,
            long pendingCount,
            long approvedCount,
            long rejectedCount) {
        return new EventMediaCollectionResponse(eventId, media, message, page, size, totalElements, totalPages, hasMore, pendingCount, approvedCount, rejectedCount);
    }

    default EventMediaDetailResponse toDetailResponse(String eventId, String mediaId, ApprovalStatus moderationStatus) {
        return toDetailResponse(mediaId, eventId, null, moderationStatus);
    }

    @Mapping(target = "mediaId", source = "mediaId")
    @Mapping(target = "eventId", source = "eventId")
    @Mapping(target = "details", source = "details")
    @Mapping(target = "moderationStatus", source = "moderationStatus")
    EventMediaDetailResponse toDetailResponse(
            String mediaId,
            String eventId,
            MediaServiceResponse details,
            ApprovalStatus moderationStatus);

    EventMediaModerationResponse toModerationResponse(
            ApprovalStatus status,
            String reason,
            String message);

    MessageResponse toMessageResponse(String message);

    @Mapping(target = "id", source = "approval.mediaId")
    @Mapping(target = "mediaId", source = "approval.mediaId")
    @Mapping(target = "status", source = "approval.status")
    @Mapping(target = "uploaderId", source = "approval.uploaderUserId")
    @Mapping(target = "uploaderName", ignore = true)
    @Mapping(target = "uploaderAvatarUrl", ignore = true)
    @Mapping(target = "uploadedAt", source = "approval.createdAt")
    @Mapping(target = "fileName", source = "approval.fileName")
    @Mapping(target = "mimeType", source = "approval.mimeType")
    @Mapping(target = "mediaType", expression = "java(resolveMediaType(approval, null))")
    @Mapping(target = "sizeBytes", source = "approval.sizeBytes")
    @Mapping(target = "reason", source = "approval.rejectionReason")
    EventMediaItemResponse toTimelineItem(EventMediaApprovalDocument approval);

    default EventMediaItemResponse toDetailedItem(EventMediaApprovalDocument approval) {
        return toDetailedItem(approval, approval != null ? approval.getUploaderUserId() : null, null, null);
    }

    default EventMediaItemResponse toDetailedItem(EventMediaApprovalDocument approval, String uploaderName, MediaServiceResponse mediaDetails) {
        return toDetailedItem(approval, uploaderName, null, mediaDetails);
    }

    @Mapping(target = "id", source = "approval.mediaId")
    @Mapping(target = "mediaId", source = "approval.mediaId")
    @Mapping(target = "status", source = "approval.status")
    @Mapping(target = "uploaderId", source = "approval.uploaderUserId")
    @Mapping(target = "uploaderName", source = "uploaderName")
    @Mapping(target = "uploaderAvatarUrl", source = "uploaderAvatarUrl")
    @Mapping(target = "uploadedAt", source = "approval.createdAt")
    @Mapping(target = "fileName", expression = "java(resolveFileName(approval, mediaDetails))")
    @Mapping(target = "mimeType", expression = "java(resolveMimeType(approval, mediaDetails))")
    @Mapping(target = "mediaType", expression = "java(resolveMediaType(approval, mediaDetails))")
    @Mapping(target = "sizeBytes", expression = "java(resolveSizeBytes(approval, mediaDetails))")
    @Mapping(target = "reason", source = "approval.rejectionReason")
    EventMediaItemResponse toDetailedItem(EventMediaApprovalDocument approval, String uploaderName, String uploaderAvatarUrl, MediaServiceResponse mediaDetails);

    default Long resolveSizeBytes(EventMediaApprovalDocument approval, MediaServiceResponse mediaDetails) {
        if (approval != null && approval.getSizeBytes() != null && approval.getSizeBytes() > 0) {
            return approval.getSizeBytes();
        }
        return mediaDetails != null ? mediaDetails.sizeBytes() : null;
    }

    default String resolveFileName(EventMediaApprovalDocument approval, MediaServiceResponse mediaDetails) {
        if (approval != null && approval.getFileName() != null) {
            return approval.getFileName();
        }
        return mediaDetails != null ? mediaDetails.resolvedTitle() : null;
    }

    default String resolveMimeType(EventMediaApprovalDocument approval, MediaServiceResponse mediaDetails) {
        if (approval != null && approval.getMimeType() != null) {
            return approval.getMimeType();
        }
        return mediaDetails != null ? mediaDetails.mimeType() : null;
    }

    default String resolveMediaType(EventMediaApprovalDocument approval, MediaServiceResponse mediaDetails) {
        if (approval != null && approval.getMediaType() != null && !"IMAGE".equalsIgnoreCase(approval.getMediaType())) {
            return approval.getMediaType();
        }
        if (mediaDetails != null && mediaDetails.mediaType() != null && !"IMAGE".equalsIgnoreCase(mediaDetails.mediaType())) {
            return mediaDetails.mediaType();
        }
        String mime = resolveMimeType(approval, mediaDetails);
        String name = resolveFileName(approval, mediaDetails);
        if ((mime != null && mime.toLowerCase().startsWith("video/"))
                || (name != null && name.toLowerCase().matches(".*\\.(mp4|webm|mov|ogg|m4v|mkv)$"))) {
            return "VIDEO";
        }
        return "IMAGE";
    }

    default String toIso(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
