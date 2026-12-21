package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.explorer.ExplorerMediaItemDTO;
import com.example.Billing.api.dto.response.explorer.StorageExplorerOverviewResponse;
import com.example.Billing.application.service.interfaces.IBillingCycleResolver;
import com.example.Billing.application.service.interfaces.IEventCostAggregator;
import com.example.Billing.application.service.interfaces.IMediaRestoreOrchestrator;
import com.example.Billing.application.service.interfaces.IStorageExplorerService;
import com.example.Billing.infrastructure.client.MediaServiceClient;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import com.example.Billing.infrastructure.client.dto.SpringPageDTO;
import com.example.Billing.infrastructure.mapper.StorageExplorerMapper;
import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import com.example.Billing.shared.exception.UpstreamServiceException;
import com.example.Billing.shared.util.PaginationUtils;
import com.example.Billing.shared.util.PeriodLedgerFilter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.*;

/**
 * Storage Explorer service delegating folder filtering/search/pagination to MediaService
 * MongoDB queries and sharing event folder indexing via IEventCostAggregator.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StorageExplorerServiceImpl implements IStorageExplorerService {

    private static final Set<String> SYSTEM_TAGS = Set.of("EVENT_COVER", "EVENT_MEDIA", "GALLERY_MEDIA", "PROFILE_PICTURE");

    private final MediaServiceClient mediaServiceClient;
    private final UserIntegrationService userIntegrationService;
    private final IEventCostAggregator eventCostAggregator;
    private final IMediaRestoreOrchestrator mediaRestoreOrchestrator;
    private final IBillingCycleResolver billingCycleResolver;
    private final StorageExplorerMapper explorerMapper;

    @Override
    public StorageExplorerOverviewResponse getExplorerOverview(String userId, Instant startDate, Instant endDate) {
        log.info("Querying Storage Explorer Overview | user: {} | period: {} to {}", userId, startDate, endDate);

        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(startDate, endDate);
        Instant periodStart = period.startDate();
        Instant periodEnd = period.effectiveEndDate();

        List<StorageUsageLedgerDTO> allUserDocs = fetchUserLedger(userId, periodStart, periodEnd);

        long uploadedMediaBytes = 0L;
        int uploadedMediaFiles = 0;
        long deletedMediaBytes = 0L;
        int deletedMediaFiles = 0;
        List<StorageUsageLedgerDTO> activeDocsInPeriod = new ArrayList<>();

        for (StorageUsageLedgerDTO doc : allUserDocs) {
            long size = doc.sizeBytes() != null ? doc.sizeBytes() : 0L;
            Instant uploadTimestamp = PeriodLedgerFilter.effectiveUploadAt(doc);
            if (isWithinRange(uploadTimestamp, periodStart, periodEnd)) {
                uploadedMediaBytes += size;
                uploadedMediaFiles++;
            }
            if (isWithinRange(doc.endAt(), periodStart, periodEnd)) {
                deletedMediaBytes += size;
                deletedMediaFiles++;
            }
            if (PeriodLedgerFilter.isActiveAsOfPeriodEnd(doc, periodStart, periodEnd)) {
                activeDocsInPeriod.add(doc);
            }
        }

        StorageExplorerOverviewResponse.FolderTreeDTO folderTree =
                buildFolderTree(userId, activeDocsInPeriod, deletedMediaBytes, deletedMediaFiles, periodStart, periodEnd);

        return StorageExplorerOverviewResponse.builder()
                .deletedMediaBytes(deletedMediaBytes)
                .deletedMediaFiles(deletedMediaFiles)
                .uploadedMediaBytes(uploadedMediaBytes)
                .uploadedMediaFiles(uploadedMediaFiles)
                .netStorageChangeBytes(uploadedMediaBytes - deletedMediaBytes)
                .folderTree(folderTree)
                .build();
    }

    @Override
    public Page<ExplorerMediaItemDTO> getFolderItems(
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
            Long maxSize) {

        IBillingCycleResolver.BillingPeriod period = billingCycleResolver.resolvePeriod(startDate, endDate);
        Pageable bounded = PaginationUtils.clamp(pageable, 20, PaginationUtils.MAX_PAGE_SIZE);
        String effectiveFolder = (folderRefId != null && !folderRefId.isBlank())
                ? "EVENT:" + folderRefId.trim()
                : (folderType != null && !folderType.isBlank() ? folderType.trim() : "ALL");

        String classificationTag = isSystemTag(tag) ? tag.trim().toUpperCase(Locale.ROOT) : null;
        List<String> customTags = (tag != null && !tag.isBlank() && !"ALL".equalsIgnoreCase(tag) && classificationTag == null)
                ? List.of(tag.trim())
                : null;

        log.info("Querying Folder Items via MediaService | user: {} | folder: {} | period: {}..{} | search: {}",
                userId, effectiveFolder, period.startDate(), period.effectiveEndDate(), search);

        SpringPageDTO<StorageUsageLedgerDTO> remotePage;
        try {
            remotePage = mediaServiceClient.queryExplorer(
                    userId, effectiveFolder, folderRefId, search, mediaType, classificationTag,
                    customTags, minSize, maxSize, period.startDate(), period.effectiveEndDate(),
                    bounded.getPageNumber(), bounded.getPageSize());
        } catch (Exception e) {
            log.error("Failed to query explorer items from MediaService for user {}: {}", userId, e.getMessage(), e);
            throw new UpstreamServiceException("Unable to retrieve storage explorer items from MediaService", e);
        }

        if (remotePage == null) {
            return Page.empty(bounded);
        }

        Map<String, UserIntegrationService.UserProfileDTO> requestProfiles = new HashMap<>();
        return remotePage.toPage(bounded).map(doc -> toExplorerMediaItemDTO(doc, requestProfiles));
    }

    @Override
    public void restoreMedia(String userId, String mediaId) {
        mediaRestoreOrchestrator.restoreMedia(userId, mediaId);
    }

    @Override
    public void permanentlyDeleteMedia(String userId, String mediaId) {
        mediaRestoreOrchestrator.permanentlyDeleteMedia(userId, mediaId);
    }

    private StorageExplorerOverviewResponse.FolderTreeDTO buildFolderTree(
            String userId,
            List<StorageUsageLedgerDTO> activeDocs,
            long deletedMediaBytes,
            int deletedMediaFiles,
            Instant periodStart,
            Instant periodEnd) {

        IEventCostAggregator.EventCatalog catalog = eventCostAggregator.buildEventCatalog(userId, activeDocs);
        Set<String> allCoverIds = catalog.allCoverIds();

        long allStorageBytes = 0L;
        long galleryBytes = 0L;
        int galleryFiles = 0;
        long eventsBytes = 0L;
        int eventsFiles = 0;
        long profileBytes = 0L;
        int profileFiles = 0;

        for (StorageUsageLedgerDTO doc : activeDocs) {
            long size = doc.sizeBytes() != null ? doc.sizeBytes() : 0L;
            allStorageBytes += size;
            boolean isCover = doc.classificationTag() == ClassificationTag.EVENT_COVER
                    || doc.domain() == MediaDomain.EVENT_COVER
                    || allCoverIds.contains(doc.domainRefId());
            if (doc.domain() == MediaDomain.EVENTS || doc.classificationTag() == ClassificationTag.EVENT_MEDIA || isCover) {
                eventsBytes += size;
                eventsFiles++;
            } else if ((doc.domain() != null && doc.domain().isProfilePicture())
                    || doc.classificationTag() == ClassificationTag.PROFILE_PICTURE) {
                profileBytes += size;
                profileFiles++;
            } else if (doc.domain() == MediaDomain.GALLERY || doc.classificationTag() == ClassificationTag.GALLERY_MEDIA) {
                galleryBytes += size;
                galleryFiles++;
            }
        }

        List<StorageExplorerOverviewResponse.EventFolderNodeDTO> eventFolderNodes =
                buildEventFolderNodes(catalog, periodStart, periodEnd);

        return StorageExplorerOverviewResponse.FolderTreeDTO.builder()
                .allStorageBytes(allStorageBytes)
                .allStorageFiles(activeDocs.size())
                .galleryBytes(galleryBytes)
                .galleryFiles(galleryFiles)
                .eventsBytes(eventsBytes)
                .eventsFiles(eventsFiles)
                .events(eventFolderNodes)
                .profilePicturesBytes(profileBytes)
                .profilePicturesFiles(profileFiles)
                .deletedMediaBytes(deletedMediaBytes)
                .deletedMediaFiles(deletedMediaFiles)
                .build();
    }

    private List<StorageExplorerOverviewResponse.EventFolderNodeDTO> buildEventFolderNodes(
            IEventCostAggregator.EventCatalog catalog,
            Instant periodStart,
            Instant periodEnd) {

        List<StorageExplorerOverviewResponse.EventFolderNodeDTO> nodes = new ArrayList<>();
        Set<String> processed = new HashSet<>();

        for (IEventCostAggregator.EventMetadata meta : catalog.eventsById().values()) {
            processed.add(meta.eventId());
            List<StorageUsageLedgerDTO> group = catalog.groupedEntries().getOrDefault(meta.eventId(), List.of());
            if (group.isEmpty() && !PeriodLedgerFilter.isWithinPeriod(meta.createdAt(), periodStart, periodEnd)) {
                continue;
            }
            long totalBytes = group.stream().mapToLong(d -> d.sizeBytes() != null ? d.sizeBytes() : 0L).sum();
            nodes.add(explorerMapper.toEventFolderNodeDTO(
                    meta.eventId(), meta.title(), meta.visibility(), totalBytes, group.size()));
        }

        for (Map.Entry<String, List<StorageUsageLedgerDTO>> entry : catalog.groupedEntries().entrySet()) {
            String eventId = entry.getKey();
            if (!processed.add(eventId)) {
                continue;
            }
            List<StorageUsageLedgerDTO> group = entry.getValue();
            String eventName = group.stream()
                    .map(StorageUsageLedgerDTO::entityName)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse("Event " + eventId);
            long totalBytes = group.stream().mapToLong(d -> d.sizeBytes() != null ? d.sizeBytes() : 0L).sum();
            nodes.add(explorerMapper.toEventFolderNodeDTO(eventId, eventName, "PUBLIC", totalBytes, group.size()));
        }

        return nodes;
    }

    private ExplorerMediaItemDTO toExplorerMediaItemDTO(
            StorageUsageLedgerDTO doc,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {

        String mediaId = doc.domainRefId() != null ? doc.domainRefId() : doc.id();
        String location = resolveOriginalLocation(doc);
        boolean canRestore = mediaRestoreOrchestrator.isWithinRestoreWindow(doc);
        boolean canPermanentlyDelete = mediaRestoreOrchestrator.canPermanentlyDelete(doc);
        boolean permanentlyDeleted = mediaRestoreOrchestrator.isPermanentlyDeleted(doc);

        UserIntegrationService.UserProfileDTO uploaderProfile =
                userIntegrationService.resolveUser(doc.uploaderUserId(), doc.uploaderName(), requestProfiles);
        UserIntegrationService.UserProfileDTO deleterProfile = (doc.deletedByUserId() != null || doc.deletedByName() != null)
                ? userIntegrationService.resolveUser(doc.deletedByUserId(), doc.deletedByName(), requestProfiles)
                : null;

        return explorerMapper.toExplorerMediaItemDTO(
                doc, uploaderProfile, deleterProfile, mediaId, location,
                canRestore, canPermanentlyDelete, permanentlyDeleted);
    }

    private String resolveOriginalLocation(StorageUsageLedgerDTO doc) {
        if (doc.domain() != null && doc.domain().isEventDomain()) {
            return "Events" + (doc.entityName() != null ? " > " + doc.entityName() : "");
        }
        if (doc.domain() != null && doc.domain().isProfilePicture()) {
            return "Profile Pictures";
        }
        return "Gallery";
    }

    private boolean isWithinRange(Instant timestamp, Instant periodStart, Instant periodEnd) {
        return timestamp != null && !timestamp.isBefore(periodStart) && !timestamp.isAfter(periodEnd);
    }

    private boolean isSystemTag(String tag) {
        return tag != null && !tag.isBlank() && SYSTEM_TAGS.contains(tag.trim().toUpperCase(Locale.ROOT));
    }

    private List<StorageUsageLedgerDTO> fetchUserLedger(String userId, Instant periodStart, Instant periodEnd) {
        try {
            List<StorageUsageLedgerDTO> all = mediaServiceClient.getAllUserStorageLedger(userId, periodStart, periodEnd, true);
            return all != null ? all : Collections.emptyList();
        } catch (Exception e) {
            log.error("Failed to fetch storage ledger from MediaService for user {}: {}", userId, e.getMessage(), e);
            throw new UpstreamServiceException("Unable to retrieve storage explorer data from MediaService", e);
        }
    }
}
