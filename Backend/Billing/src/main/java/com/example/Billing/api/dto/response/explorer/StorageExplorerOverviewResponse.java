package com.example.Billing.api.dto.response.explorer;

import lombok.Builder;

import java.util.List;

@Builder
public record StorageExplorerOverviewResponse(
        Long deletedMediaBytes,
        Integer deletedMediaFiles,
        Long uploadedMediaBytes,
        Integer uploadedMediaFiles,
        Long netStorageChangeBytes,
        FolderTreeDTO folderTree
) {
    @Builder
    public record FolderTreeDTO(
            Long allStorageBytes,
            Integer allStorageFiles,
            Long galleryBytes,
            Integer galleryFiles,
            Long eventsBytes,
            Integer eventsFiles,
            List<EventFolderNodeDTO> events,
            Long profilePicturesBytes,
            Integer profilePicturesFiles,
            Long deletedMediaBytes,
            Integer deletedMediaFiles
    ) {}

    @Builder
    public record EventFolderNodeDTO(
            String eventId,
            String eventName,
            String visibility,
            Long totalBytes,
            Integer fileCount
    ) {}
}
