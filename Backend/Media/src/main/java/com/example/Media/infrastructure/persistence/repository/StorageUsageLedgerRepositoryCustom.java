package com.example.Media.infrastructure.persistence.repository;

import com.example.Media.api.dto.response.MediaActivityEntryProjection;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;

/**
 * Custom MongoTemplate query fragment for Storage Explorer and Activity Log
 * filtering, projection, and database-level pagination.
 */
public interface StorageUsageLedgerRepositoryCustom {

    Page<StorageUsageLedgerDocument> queryExplorerItems(
            String userId,
            String folder,
            String eventId,
            String search,
            String mediaType,
            String classificationTag,
            List<String> customTags,
            Long minSize,
            Long maxSize,
            Instant startDate,
            Instant endDate,
            Pageable pageable);

    Page<MediaActivityEntryProjection> queryActivityLogs(
            String userId,
            Instant startDate,
            Instant endDate,
            String pill,
            String search,
            String eventId,
            Pageable pageable);
}
