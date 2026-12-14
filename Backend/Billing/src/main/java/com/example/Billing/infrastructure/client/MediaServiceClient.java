package com.example.Billing.infrastructure.client;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.infrastructure.client.dto.CategorySummaryDTO;
import com.example.Billing.infrastructure.client.dto.MediaActivityEntryDTO;
import com.example.Billing.infrastructure.client.dto.MediaStorageUsageDTO;
import com.example.Billing.infrastructure.client.dto.MediaTypeSummaryDTO;
import com.example.Billing.infrastructure.client.dto.SpringPageDTO;
import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;

/**
 * Feign client for the Media microservice.
 * MediaService is the single source of truth for physical media storage,
 * storage usage ledgers, and server-side MongoDB telemetry aggregations.
 */
@FeignClient(
    name = "media-service",
    url = "${media.service.url}"
)
public interface MediaServiceClient {

    @GetMapping("/internal/api/v1/media/usage")
    MediaStorageUsageDTO getStorageUsage(@RequestParam("userId") String userId);

    @GetMapping("/internal/api/v1/media/ledger/user")
    SpringPageDTO<StorageUsageLedgerDTO> getUserStorageLedger(
        @RequestParam("userId") String userId,
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam("page") int page,
        @RequestParam("size") int size,
        @RequestParam(value = "strictPeriod", defaultValue = "false") boolean strictPeriod
    );

    default SpringPageDTO<StorageUsageLedgerDTO> getUserStorageLedger(
            String userId, Instant startDate, Instant endDate, int page, int size) {
        return getUserStorageLedger(userId, startDate, endDate, page, size, false);
    }

    @GetMapping("/internal/api/v1/media/ledger/user/all")
    List<StorageUsageLedgerDTO> getAllUserStorageLedger(
        @RequestParam("userId") String userId,
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam(value = "strictPeriod", defaultValue = "false") boolean strictPeriod
    );

    default List<StorageUsageLedgerDTO> getAllUserStorageLedger(
            String userId, Instant startDate, Instant endDate) {
        return getAllUserStorageLedger(userId, startDate, endDate, false);
    }

    @GetMapping("/internal/api/v1/media/ledger/item/{mediaId}")
    StorageUsageLedgerDTO getLedgerItem(
        @PathVariable("mediaId") String mediaId,
        @RequestParam("userId") String userId
    );

    @GetMapping("/internal/api/v1/media/ledger")
    SpringPageDTO<StorageUsageLedgerDTO> getLedgerEntries(
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam("page") int page,
        @RequestParam("size") int size
    );

    @GetMapping("/internal/api/v1/media/telemetry/categories")
    List<CategorySummaryDTO> aggregateCategories(
        @RequestParam("userId") String userId,
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam(value = "strictPeriod", defaultValue = "false") boolean strictPeriod
    );

    default List<CategorySummaryDTO> aggregateCategories(
            String userId, Instant startDate, Instant endDate) {
        return aggregateCategories(userId, startDate, endDate, false);
    }

    @GetMapping("/internal/api/v1/media/telemetry/media-types")
    List<MediaTypeSummaryDTO> aggregateMediaTypes(
        @RequestParam("userId") String userId,
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam(value = "strictPeriod", defaultValue = "false") boolean strictPeriod
    );

    default List<MediaTypeSummaryDTO> aggregateMediaTypes(
            String userId, Instant startDate, Instant endDate) {
        return aggregateMediaTypes(userId, startDate, endDate, false);
    }

    @GetMapping("/internal/api/v1/media/telemetry/explorer")
    SpringPageDTO<StorageUsageLedgerDTO> queryExplorer(
        @RequestParam("userId") String userId,
        @RequestParam(value = "folder", defaultValue = "ALL") String folder,
        @RequestParam(value = "eventId", required = false) String eventId,
        @RequestParam(value = "search", required = false) String search,
        @RequestParam(value = "mediaType", required = false) String mediaType,
        @RequestParam(value = "classificationTag", required = false) String classificationTag,
        @RequestParam(value = "customTags", required = false) List<String> customTags,
        @RequestParam(value = "minSize", required = false) Long minSize,
        @RequestParam(value = "maxSize", required = false) Long maxSize,
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "20") int size
    );

    @GetMapping("/internal/api/v1/media/telemetry/activity")
    SpringPageDTO<MediaActivityEntryDTO> queryActivity(
        @RequestParam("userId") String userId,
        @RequestParam(value = "startDate", required = false) Instant startDate,
        @RequestParam(value = "endDate", required = false) Instant endDate,
        @RequestParam(value = "pill", defaultValue = "ALL") String pill,
        @RequestParam(value = "search", required = false) String search,
        @RequestParam(value = "eventId", required = false) String eventId,
        @RequestParam(value = "page", defaultValue = "0") int page,
        @RequestParam(value = "size", defaultValue = "20") int size
    );

    @PostMapping("/internal/api/v1/media/{mediaId}/restore")
    ResponseEntity<Void> restoreMedia(
        @PathVariable("mediaId") String mediaId,
        @RequestParam("userId") String userId
    );

    @DeleteMapping("/internal/api/v1/media/{mediaId}")
    ResponseEntity<Void> softDeleteMedia(
        @PathVariable("mediaId") String mediaId,
        @RequestParam("userId") String userId
    );

    @DeleteMapping("/internal/api/v1/media/{mediaId}/permanent")
    ResponseEntity<Void> permanentlyDeleteMedia(
        @PathVariable("mediaId") String mediaId,
        @RequestParam("userId") String userId
    );

    @PutMapping("/internal/api/v1/media/{mediaId}/classify")
    ResponseEntity<Void> reclassifyMedia(
        @PathVariable("mediaId") String mediaId,
        @RequestParam("domain") MediaDomain domain,
        @RequestParam(value = "entityRefId", required = false) String entityRefId,
        @RequestParam(value = "entityName", required = false) String entityName,
        @RequestParam(value = "classificationTag", required = false) ClassificationTag classificationTag,
        @RequestParam(value = "ownerUserId", required = false) String ownerUserId
    );
}
