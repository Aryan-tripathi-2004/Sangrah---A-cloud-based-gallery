package com.example.Event.infrastructure.mapper;

import com.example.Event.api.dto.request.EventRequest;
import com.example.Event.api.dto.response.CollaboratorResponse;
import com.example.Event.api.dto.response.EventCreateResponse;
import com.example.Event.api.dto.response.EventDeleteResponse;
import com.example.Event.api.dto.response.EventResponse;
import com.example.Event.api.dto.response.EventSettingsResponse;
import com.example.Event.api.dto.response.EventSummaryResponse;
import com.example.Event.api.dto.response.EventUpdateResponse;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.shared.enums.AccessStatus;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;
import org.mapstruct.ReportingPolicy;

import java.time.Instant;
import java.util.List;

@Mapper(
    componentModel = MappingConstants.ComponentModel.SPRING,
    injectionStrategy = InjectionStrategy.CONSTRUCTOR,
    unmappedTargetPolicy = ReportingPolicy.IGNORE
)
public interface EventMapper {

    @Mapping(target = "eventId", source = "document.id")
    @Mapping(target = "id", source = "document.id")
    @Mapping(target = "eventDate", source = "document.eventDate")
    @Mapping(target = "createdAt", source = "document.createdAt")
    @Mapping(target = "deletedAt", source = "document.deletedAt")
    @Mapping(target = "scheduledPurgeAt", source = "document.scheduledPurgeAt")
    @Mapping(target = "activityVisibility", expression = "java(document != null ? document.resolvedActivityVisibility() : null)")
    @Mapping(target = "status", source = "document.status")
    @Mapping(target = "accessStatus", source = "accessStatus")
    @Mapping(target = "requiresApproval", source = "requiresApproval")
    @Mapping(target = "message", source = "message")
    EventResponse toResponse(
            EventDocument document,
            AccessStatus accessStatus,
            Boolean requiresApproval,
            String message);

    default EventResponse toResponse(EventDocument document) {
        return toResponse(document, null, null, null);
    }

    @Mapping(target = "eventId", source = "document.id")
    @Mapping(target = "id", source = "document.id")
    @Mapping(target = "title", source = "document.title")
    @Mapping(target = "message", source = "message")
    EventCreateResponse toCreateResponse(EventDocument document, String message);

    @Mapping(target = "eventId", source = "document.id")
    @Mapping(target = "id", source = "document.id")
    @Mapping(target = "eventDate", source = "document.eventDate")
    @Mapping(target = "createdAt", source = "document.createdAt")
    @Mapping(target = "deletedAt", source = "document.deletedAt")
    @Mapping(target = "scheduledPurgeAt", source = "document.scheduledPurgeAt")
    @Mapping(target = "status", source = "document.status")
    @Mapping(target = "moderationEnabled", expression = "java(document != null && isOwner ? document.isModerationEnabled() : null)")
    @Mapping(target = "collaborators", expression = "java(document != null && isOwner ? toCollaboratorResponses(document.getCollaborators()) : null)")
    @Mapping(target = "accessStatus", source = "accessStatus")
    @Mapping(target = "pendingRequestsCount", source = "pendingRequestsCount")
    @Mapping(target = "mediaCount", source = "mediaCount")
    @Mapping(target = "photoCount", source = "photoCount")
    @Mapping(target = "videoCount", source = "videoCount")
    EventSummaryResponse toSummaryWithAccess(
            EventDocument document,
            String accessStatus,
            boolean isOwner,
            Integer pendingRequestsCount,
            Long mediaCount,
            Long photoCount,
            Long videoCount);

    default EventSummaryResponse toSummaryWithAccess(
            EventDocument document,
            String accessStatus,
            boolean isOwner,
            Integer pendingRequestsCount,
            Long mediaCount) {
        return toSummaryWithAccess(document, accessStatus, isOwner, pendingRequestsCount, mediaCount, null, null);
    }

    default EventSummaryResponse toSummaryWithAccess(
            EventDocument document,
            String accessStatus,
            boolean isOwner,
            Integer pendingRequestsCount) {
        return toSummaryWithAccess(document, accessStatus, isOwner, pendingRequestsCount, null, null, null);
    }

    default EventSummaryResponse toPublicSummary(EventDocument document) {
        return toSummaryWithAccess(document, null, false, null, null);
    }

    default EventSummaryResponse toOwnerSummary(EventDocument document) {
        return toSummaryWithAccess(document, "OWNER", true, null, null);
    }

    default EventSummaryResponse toOwnerSummaryWithPendingCount(EventDocument document, Integer pendingRequestsCount) {
        return toSummaryWithAccess(document, "OWNER", true, pendingRequestsCount, null);
    }

    default EventSummaryResponse toSummaryWithAccess(EventDocument document, String accessStatus, boolean isOwner) {
        return toSummaryWithAccess(document, accessStatus, isOwner, null, null);
    }

    @Mapping(target = "eventId", source = "document.id")
    @Mapping(target = "id", source = "document.id")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "message", source = "message")
    EventUpdateResponse toUpdateResponse(EventDocument document, String status, String message);

    EventDeleteResponse toDeleteResponse(String eventId, String message);

    @Mapping(target = "activityVisibility", expression = "java(document != null ? document.resolvedActivityVisibility() : null)")
    EventSettingsResponse toSettingsResponse(EventDocument document);

    @Mapping(target = "eventDate", ignore = true)
    @Mapping(target = "title", expression = "java(request.title() != null ? request.title().trim() : null)")
    @Mapping(target = "description", expression = "java(request.description() != null && !request.description().isBlank() ? request.description().trim() : null)")
    @Mapping(target = "visibility", expression = "java(request.resolvedVisibility())")
    @Mapping(target = "moderationEnabled", expression = "java(request.moderationEnabledOrDefault())")
    @Mapping(target = "activityVisibility", expression = "java(request.resolvedActivityVisibility())")
    EventDocument toDocument(EventRequest request);

    CollaboratorResponse toCollaboratorResponse(EventDocument.EventCollaborator collaborator);

    List<CollaboratorResponse> toCollaboratorResponses(List<EventDocument.EventCollaborator> collaborators);

    default String toIso(Instant instant) {
        return instant == null ? null : instant.toString();
    }
}
