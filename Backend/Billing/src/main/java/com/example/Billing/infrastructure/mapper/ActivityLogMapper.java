package com.example.Billing.infrastructure.mapper;

import com.example.Billing.api.dto.response.activity.ActivityLogResponse;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import com.example.Billing.infrastructure.client.dto.EventActivityLogDTO;
import com.example.Billing.infrastructure.client.dto.MediaActivityEntryDTO;
import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import org.mapstruct.Builder;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        injectionStrategy = InjectionStrategy.CONSTRUCTOR,
        builder = @Builder(disableBuilder = true),
        imports = {Instant.class, UUID.class, ClassificationTag.class, MediaDomain.class}
)
public interface ActivityLogMapper {

    @Mapping(target = "id", source = "entry.id")
    @Mapping(target = "action", expression = "java(entry.action() != null ? entry.action() : \"UPLOAD\")")
    @Mapping(target = "fileName", expression = "java(entry.fileName() != null ? entry.fileName() : \"file\")")
    @Mapping(target = "mediaType", expression = "java(entry.mediaType() != null ? entry.mediaType().name() : \"IMAGE\")")
    @Mapping(target = "category", source = "entry.category")
    @Mapping(target = "classificationTag", expression = "java(resolveMediaClassificationTag(entry))")
    @Mapping(target = "eventOrAlbum", source = "eventOrAlbum")
    @Mapping(target = "role", expression = "java(entry.role() != null ? entry.role().name() : \"OWNER\")")
    @Mapping(target = "sizeDeltaBytes", expression = "java(entry.sizeDeltaBytes() != null ? entry.sizeDeltaBytes() : 0L)")
    @Mapping(target = "storageChangeBytes", expression = "java(entry.sizeDeltaBytes() != null ? entry.sizeDeltaBytes() : 0L)")
    @Mapping(target = "timestamp", source = "entry.timestamp")
    @Mapping(target = "actorUserId", source = "entry.actorUserId")
    @Mapping(target = "actorName", source = "actorProfile.displayName")
    @Mapping(target = "actorAvatarUrl", source = "actorProfile.avatarUrl")
    @Mapping(target = "mediaId", source = "entry.domainRefId")
    @Mapping(target = "mediaPreviewIds", expression = "java(singletonMediaList(entry.domainRefId()))")
    @Mapping(target = "mediaAffectedCount", constant = "1")
    @Mapping(target = "details", source = "details")
    ActivityLogResponse.ActivityLogItemDTO fromMediaEntry(
            MediaActivityEntryDTO entry,
            UserIntegrationService.UserProfileDTO actorProfile,
            String eventOrAlbum,
            String details
    );

    @Mapping(target = "id", expression = "java(eventLog.id() != null ? eventLog.id() : UUID.randomUUID().toString())")
    @Mapping(target = "action", expression = "java(eventLog.actionType() != null ? eventLog.actionType() : \"EVENT_ACTION\")")
    @Mapping(target = "fileName", expression = "java(eventLog.fileName() != null ? eventLog.fileName() : \"-\")")
    @Mapping(target = "mediaType", expression = "java(eventLog.mediaType() != null ? eventLog.mediaType() : \"-\")")
    @Mapping(target = "category", constant = "EVENTS")
    @Mapping(target = "classificationTag", expression = "java(resolveEventClassificationTag(eventLog))")
    @Mapping(target = "eventOrAlbum", source = "eventOrAlbum")
    @Mapping(target = "role", expression = "java(eventLog.actorRole() != null ? eventLog.actorRole() : \"COLLABORATOR\")")
    @Mapping(target = "sizeDeltaBytes", expression = "java(eventLog.signedSizeDeltaBytes() != null ? eventLog.signedSizeDeltaBytes() : 0L)")
    @Mapping(target = "storageChangeBytes", expression = "java(eventLog.signedSizeDeltaBytes() != null ? eventLog.signedSizeDeltaBytes() : 0L)")
    @Mapping(target = "timestamp", expression = "java(eventLog.timestamp() != null ? eventLog.timestamp() : Instant.now())")
    @Mapping(target = "actorUserId", source = "eventLog.actorUserId")
    @Mapping(target = "actorName", source = "actorProfile.displayName")
    @Mapping(target = "actorAvatarUrl", source = "actorProfile.avatarUrl")
    @Mapping(target = "mediaId", source = "eventLog.mediaId")
    @Mapping(target = "mediaPreviewIds", expression = "java(singletonMediaList(eventLog.mediaId()))")
    @Mapping(target = "mediaAffectedCount", expression = "java(eventLog.mediaId() != null && !eventLog.mediaId().isBlank() ? 1 : 0)")
    @Mapping(target = "details", source = "sanitizedDetails")
    ActivityLogResponse.ActivityLogItemDTO fromEventLog(
            EventActivityLogDTO eventLog,
            UserIntegrationService.UserProfileDTO actorProfile,
            String eventOrAlbum,
            String sanitizedDetails
    );

    default List<String> singletonMediaList(String mediaId) {
        return (mediaId != null && !mediaId.isBlank()) ? List.of(mediaId) : List.of();
    }

    default String resolveMediaClassificationTag(MediaActivityEntryDTO entry) {
        if (entry.classificationTag() != null) {
            return entry.classificationTag().name();
        }
        if (entry.domain() == MediaDomain.EVENT_COVER) {
            return ClassificationTag.EVENT_COVER.name();
        }
        return null;
    }

    default String resolveEventClassificationTag(EventActivityLogDTO eventLog) {
        if (eventLog.actionType() != null && eventLog.actionType().toUpperCase().contains("COVER")) {
            return ClassificationTag.EVENT_COVER.name();
        }
        return null;
    }
}
