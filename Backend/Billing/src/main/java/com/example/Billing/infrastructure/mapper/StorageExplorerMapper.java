package com.example.Billing.infrastructure.mapper;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.explorer.ExplorerMediaItemDTO;
import com.example.Billing.api.dto.response.explorer.StorageExplorerOverviewResponse;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import org.mapstruct.Builder;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingConstants;

import java.time.Instant;
import java.util.Collections;

@Mapper(
        componentModel = MappingConstants.ComponentModel.SPRING,
        injectionStrategy = InjectionStrategy.CONSTRUCTOR,
        builder = @Builder(disableBuilder = true),
        imports = {Collections.class}
)
public interface StorageExplorerMapper {

    @Mapping(target = "id", source = "mediaId")
    @Mapping(target = "fileName", expression = "java(doc.fileName() != null ? doc.fileName() : \"file\")")
    @Mapping(target = "mediaType", expression = "java(doc.mediaType() != null ? doc.mediaType().name() : \"IMAGE\")")
    @Mapping(target = "classificationTag", expression = "java(doc.classificationTag() != null ? doc.classificationTag().name() : null)")
    @Mapping(target = "domain", expression = "java(doc.domain() != null ? doc.domain().name() : null)")
    @Mapping(target = "originalLocation", source = "originalLocation")
    @Mapping(target = "sizeBytes", expression = "java(doc.sizeBytes() != null ? doc.sizeBytes() : 0L)")
    @Mapping(target = "uploaderUserId", expression = "java(uploaderProfile != null && uploaderProfile.id() != null ? uploaderProfile.id() : doc.uploaderUserId())")
    @Mapping(target = "uploaderName", expression = "java(uploaderProfile != null ? uploaderProfile.displayName() : null)")
    @Mapping(target = "uploaderRole", expression = "java(doc.uploaderRole() != null ? doc.uploaderRole().name() : \"OWNER\")")
    @Mapping(target = "uploaderAvatarUrl", expression = "java(uploaderProfile != null ? uploaderProfile.avatarUrl() : null)")
    @Mapping(target = "deletedByUserId", expression = "java(deleterProfile != null && deleterProfile.id() != null ? deleterProfile.id() : doc.deletedByUserId())")
    @Mapping(target = "deletedByName", expression = "java(deleterProfile != null ? deleterProfile.displayName() : null)")
    @Mapping(target = "deletedByAvatarUrl", expression = "java(deleterProfile != null ? deleterProfile.avatarUrl() : null)")
    @Mapping(target = "deletedAt", source = "doc.endAt")
    @Mapping(target = "uploadedAt", expression = "java(doc.startAt() != null ? doc.startAt() : doc.createdAt())")
    @Mapping(target = "canRestore", source = "canRestore")
    @Mapping(target = "canPermanentlyDelete", source = "canPermanentlyDelete")
    @Mapping(target = "permanentlyDeleted", source = "permanentlyDeleted")
    @Mapping(target = "permanentlyDeletedAt", source = "doc.permanentlyDeletedAt")
    @Mapping(target = "customTags", expression = "java(doc.customTags() != null ? doc.customTags() : Collections.emptyList())")
    @Mapping(target = "mimeType", source = "doc.mimeType")
    @Mapping(target = "entityRefId", source = "doc.entityRefId")
    @Mapping(target = "entityName", source = "doc.entityName")
    ExplorerMediaItemDTO toExplorerMediaItemDTO(
            StorageUsageLedgerDTO doc,
            UserIntegrationService.UserProfileDTO uploaderProfile,
            UserIntegrationService.UserProfileDTO deleterProfile,
            String mediaId,
            String originalLocation,
            boolean canRestore,
            boolean canPermanentlyDelete,
            boolean permanentlyDeleted
    );

    StorageExplorerOverviewResponse.EventFolderNodeDTO toEventFolderNodeDTO(
            String eventId,
            String eventName,
            String visibility,
            Long totalBytes,
            Integer fileCount
    );
}
