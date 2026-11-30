package com.example.Billing.application.service.interfaces;

import com.example.Billing.api.dto.response.explorer.ExplorerMediaItemDTO;
import com.example.Billing.api.dto.response.explorer.StorageExplorerOverviewResponse;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

public interface IStorageExplorerService {
    StorageExplorerOverviewResponse getExplorerOverview(String userId, Instant startDate, Instant endDate);

    Page<ExplorerMediaItemDTO> getFolderItems(
            String userId,
            String folderType,
            String folderRefId,
            Instant startDate,
            Instant endDate,
            Pageable pageable,
            String search,
            String mediaType,
            String tag,
            Long minSize,
            Long maxSize
    );

    void restoreMedia(String userId, String mediaId);

    void permanentlyDeleteMedia(String userId, String mediaId);
}
