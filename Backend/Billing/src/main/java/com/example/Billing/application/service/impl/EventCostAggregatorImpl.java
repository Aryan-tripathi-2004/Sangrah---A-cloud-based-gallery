package com.example.Billing.application.service.impl;

import com.example.Billing.api.dto.response.StorageUsageLedgerDTO;
import com.example.Billing.api.dto.response.analytics.UsageAnalyticsResponse;
import com.example.Billing.api.dto.response.dashboard.BillingDashboardResponse;
import com.example.Billing.application.service.interfaces.IBillingCycleResolver;
import com.example.Billing.application.service.interfaces.IEventCostAggregator;
import com.example.Billing.infrastructure.client.EventServiceClient;
import com.example.Billing.infrastructure.client.UserIntegrationService;
import com.example.Billing.shared.enums.ClassificationTag;
import com.example.Billing.shared.enums.MediaDomain;
import com.example.Billing.shared.enums.MediaType;
import com.example.Billing.shared.enums.UploaderRole;
import com.example.Billing.shared.exception.UpstreamServiceException;
import com.example.Billing.shared.util.BillingCalculator;
import feign.FeignException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * Shared domain service aggregating Event metadata, period-clamped storage costs,
 * role-based cost splits (from actual per-role GB-days), and contributor breakdowns.
 */
@Slf4j
@Service
public class EventCostAggregatorImpl implements IEventCostAggregator {

    private final EventServiceClient eventServiceClient;
    private final UserIntegrationService userIntegrationService;
    private final BillingCalculator calculator;
    private final IBillingCycleResolver billingCycleResolver;
    private final Executor billingTaskExecutor;

    public EventCostAggregatorImpl(
            EventServiceClient eventServiceClient,
            UserIntegrationService userIntegrationService,
            BillingCalculator calculator,
            IBillingCycleResolver billingCycleResolver,
            @Qualifier("billingTaskExecutor") Executor billingTaskExecutor) {
        this.eventServiceClient = eventServiceClient;
        this.userIntegrationService = userIntegrationService;
        this.calculator = calculator;
        this.billingCycleResolver = billingCycleResolver;
        this.billingTaskExecutor = billingTaskExecutor;
    }

    @Override
    public EventCatalog buildEventCatalog(String userId, List<StorageUsageLedgerDTO> entries) {
        return buildEventCatalogFromEvents(fetchUserEvents(userId), entries);
    }

    private EventCatalog buildEventCatalogFromEvents(
            List<Map<String, Object>> rawEvents,
            List<StorageUsageLedgerDTO> entries) {
        Map<String, EventMetadata> eventsById = new LinkedHashMap<>();
        Set<String> allCoverIds = new HashSet<>();

        for (Map<String, Object> raw : rawEvents) {
            EventMetadata meta = toEventMetadata(raw);
            if (meta != null) {
                eventsById.put(meta.eventId(), meta);
                if (meta.coverImageId() != null) {
                    allCoverIds.add(meta.coverImageId());
                }
            }
        }

        Map<String, List<StorageUsageLedgerDTO>> grouped = new LinkedHashMap<>();
        Map<String, List<StorageUsageLedgerDTO>> byDomainRefId = new HashMap<>();
        Map<String, Set<String>> seenKeysByEvent = new HashMap<>();

        for (StorageUsageLedgerDTO d : entries) {
            if (d.domainRefId() != null) {
                byDomainRefId.computeIfAbsent(d.domainRefId(), k -> new ArrayList<>()).add(d);
            }
            if (isEventDomain(d) && d.entityRefId() != null && !d.entityRefId().isBlank()) {
                addUniqueToGroup(grouped, seenKeysByEvent, d.entityRefId(), d);
            }
        }

        for (EventMetadata meta : eventsById.values()) {
            if (meta.coverImageId() != null) {
                linkDocsByRef(byDomainRefId, grouped, seenKeysByEvent, meta.eventId(), meta.coverImageId());
            }
            for (String mediaId : meta.mediaIds()) {
                linkDocsByRef(byDomainRefId, grouped, seenKeysByEvent, meta.eventId(), mediaId);
            }
        }

        return new EventCatalog(eventsById, allCoverIds, grouped);
    }

    @Override
    public List<BillingDashboardResponse.EventBillingItemDTO> aggregateEventBreakdown(
            String userId,
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {
        return aggregateEventBreakdown(userId, entries, fetchUserEvents(userId), periodStart, effectivePeriodEnd, requestProfiles);
    }

    @Override
    public List<BillingDashboardResponse.EventBillingItemDTO> aggregateEventBreakdown(
            String userId,
            List<StorageUsageLedgerDTO> entries,
            List<Map<String, Object>> preFetchedEvents,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {

        preWarmProfiles(entries, requestProfiles);
        EventCatalog catalog = buildEventCatalogFromEvents(preFetchedEvents != null ? preFetchedEvents : List.of(), entries);
        List<BillingDashboardResponse.EventBillingItemDTO> items = new ArrayList<>();
        Set<String> processedEventIds = new HashSet<>();

        for (EventMetadata meta : catalog.eventsById().values()) {
            processedEventIds.add(meta.eventId());
            List<StorageUsageLedgerDTO> docs = catalog.groupedEntries().getOrDefault(meta.eventId(), List.of());
            String coverId = meta.coverImageId() != null ? meta.coverImageId() : findCoverMediaId(docs);
            items.add(calculateEventBillingItem(
                    meta.eventId(), meta.title(), coverId, meta.visibility(),
                    docs, periodStart, effectivePeriodEnd, requestProfiles));
        }

        for (Map.Entry<String, List<StorageUsageLedgerDTO>> entry : catalog.groupedEntries().entrySet()) {
            String eventId = entry.getKey();
            if (processedEventIds.contains(eventId)) {
                continue;
            }
            List<StorageUsageLedgerDTO> docs = entry.getValue();
            String eventName = docs.stream()
                    .map(StorageUsageLedgerDTO::entityName)
                    .filter(n -> n != null && !n.isBlank())
                    .findFirst()
                    .orElse("Event " + eventId);
            items.add(calculateEventBillingItem(
                    eventId, eventName, findCoverMediaId(docs), "PUBLIC",
                    docs, periodStart, effectivePeriodEnd, requestProfiles));
        }

        return items;
    }

    @Override
    public List<BillingDashboardResponse.EventContributorDTO> aggregateEventContributors(
            String userId,
            String eventId,
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {

        EventCatalog catalog = buildEventCatalog(userId, entries);
        List<StorageUsageLedgerDTO> docs = new ArrayList<>(
                catalog.groupedEntries().getOrDefault(eventId, List.of()));
        if (docs.isEmpty()) {
            enrichSingleEventDocs(eventId, entries, docs);
        }

        long totalSize = docs.stream().mapToLong(d -> d.sizeBytes() != null ? d.sizeBytes() : 0L).sum();
        BigDecimal totalSizeBd = BigDecimal.valueOf(totalSize > 0 ? totalSize : 1L);
        preWarmProfiles(docs, requestProfiles);
        return buildEventContributorsList(docs, totalSize, totalSizeBd, periodStart, effectivePeriodEnd, requestProfiles);
    }

    @Override
    public List<UsageAnalyticsResponse.ContributorUsageDTO> aggregateGlobalContributors(
            List<StorageUsageLedgerDTO> entries,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {

        preWarmProfiles(entries, requestProfiles);
        Map<String, List<StorageUsageLedgerDTO>> contributorGroups = entries.stream()
                .filter(d -> d.uploaderUserId() != null && !d.uploaderUserId().isBlank())
                .collect(Collectors.groupingBy(StorageUsageLedgerDTO::uploaderUserId));

        long totalContributorStorage = entries.stream()
                .filter(StorageUsageLedgerDTO::isActive)
                .mapToLong(d -> d.sizeBytes() != null ? d.sizeBytes() : 0L)
                .sum();
        BigDecimal totalContBd = BigDecimal.valueOf(totalContributorStorage > 0 ? totalContributorStorage : 1L);

        List<UsageAnalyticsResponse.ContributorUsageDTO> list = new ArrayList<>();
        for (Map.Entry<String, List<StorageUsageLedgerDTO>> e : contributorGroups.entrySet()) {
            String cUserId = e.getKey();
            List<StorageUsageLedgerDTO> docs = e.getValue();
            String rawName = docs.stream()
                    .map(StorageUsageLedgerDTO::uploaderName)
                    .filter(n -> n != null && !n.isBlank())
                    .findFirst()
                    .orElse(null);
            UserIntegrationService.UserProfileDTO profile =
                    userIntegrationService.resolveUser(cUserId, rawName, requestProfiles);
            String role = docs.stream()
                    .map(StorageUsageLedgerDTO::uploaderRole)
                    .filter(Objects::nonNull)
                    .map(Enum::name)
                    .findFirst()
                    .orElse("CONTRIBUTOR");

            long cStorage = docs.stream()
                    .filter(StorageUsageLedgerDTO::isActive)
                    .mapToLong(d -> d.sizeBytes() != null ? d.sizeBytes() : 0L)
                    .sum();
            BigDecimal sharePct = BigDecimal.valueOf(cStorage)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(totalContBd, 1, RoundingMode.HALF_UP);

            BigDecimal cGbDays = BigDecimal.ZERO;
            for (StorageUsageLedgerDTO d : docs) {
                cGbDays = cGbDays.add(toClampedGbDays(d, periodStart, effectivePeriodEnd));
            }

            list.add(UsageAnalyticsResponse.ContributorUsageDTO.builder()
                    .contributorUserId(cUserId)
                    .contributorName(profile.displayName())
                    .contributorAvatarUrl(profile.avatarUrl())
                    .role(role)
                    .fileCount(docs.size())
                    .storageBytes(cStorage)
                    .sharePercentage(sharePct)
                    .cost(calculator.calculateCost(cGbDays))
                    .build());
        }

        list.sort((a, b) -> Long.compare(b.storageBytes(), a.storageBytes()));
        return list;
    }

    private BillingDashboardResponse.EventBillingItemDTO calculateEventBillingItem(
            String eventId,
            String eventName,
            String coverMediaId,
            String visibility,
            List<StorageUsageLedgerDTO> docs,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {

        long coversSize = 0L;
        int coversCount = 0;
        BigDecimal coversGbDays = BigDecimal.ZERO;
        long imagesSize = 0L;
        int imagesCount = 0;
        BigDecimal imagesGbDays = BigDecimal.ZERO;
        long videosSize = 0L;
        int videosCount = 0;
        BigDecimal videosGbDays = BigDecimal.ZERO;

        long ownerBytes = 0L;
        long collabBytes = 0L;
        long guestBytes = 0L;
        BigDecimal ownerGbDays = BigDecimal.ZERO;
        BigDecimal collabGbDays = BigDecimal.ZERO;
        BigDecimal guestGbDays = BigDecimal.ZERO;

        for (StorageUsageLedgerDTO d : docs) {
            long size = d.sizeBytes() != null ? d.sizeBytes() : 0L;
            BigDecimal gbDays = toClampedGbDays(d, periodStart, effectivePeriodEnd);

            if (isCover(d)) {
                coversSize += size;
                coversCount++;
                coversGbDays = coversGbDays.add(gbDays);
            } else if (d.mediaType() == MediaType.VIDEO) {
                videosSize += size;
                videosCount++;
                videosGbDays = videosGbDays.add(gbDays);
            } else {
                imagesSize += size;
                imagesCount++;
                imagesGbDays = imagesGbDays.add(gbDays);
            }

            if (d.uploaderRole() == UploaderRole.COLLABORATOR) {
                collabBytes += size;
                collabGbDays = collabGbDays.add(gbDays);
            } else if (d.uploaderRole() == UploaderRole.GUEST) {
                guestBytes += size;
                guestGbDays = guestGbDays.add(gbDays);
            } else {
                ownerBytes += size;
                ownerGbDays = ownerGbDays.add(gbDays);
            }
        }

        long totalSize = coversSize + imagesSize + videosSize;
        BigDecimal totalBill = calculator.calculateCost(coversGbDays.add(imagesGbDays).add(videosGbDays));
        BigDecimal totalSizeBd = BigDecimal.valueOf(totalSize > 0 ? totalSize : 1L);

        BigDecimal ownerShare = totalSize > 0 ? percent(ownerBytes, totalSizeBd) : BigDecimal.valueOf(100);
        BigDecimal collabShare = totalSize > 0 ? percent(collabBytes, totalSizeBd) : BigDecimal.ZERO;
        BigDecimal guestShare = totalSize > 0 ? percent(guestBytes, totalSizeBd) : BigDecimal.ZERO;

        List<BillingDashboardResponse.EventContributorDTO> contributors =
                buildEventContributorsList(docs, totalSize, totalSizeBd, periodStart, effectivePeriodEnd, requestProfiles);

        return BillingDashboardResponse.EventBillingItemDTO.builder()
                .eventId(eventId)
                .eventName(eventName)
                .coverMediaId(coverMediaId)
                .visibility(visibility != null ? visibility : "PUBLIC")
                .coversSize(coversSize)
                .coversCost(calculator.calculateCost(coversGbDays))
                .coversCount(coversCount)
                .eventImagesSize(imagesSize)
                .eventImagesCost(calculator.calculateCost(imagesGbDays))
                .eventImagesCount(imagesCount)
                .eventVideosSize(videosSize)
                .eventVideosCost(calculator.calculateCost(videosGbDays))
                .eventVideosCount(videosCount)
                .totalBill(totalBill)
                .totalSize(totalSize)
                .ownerSharePercent(ownerShare)
                .collabSharePercent(collabShare)
                .guestSharePercent(guestShare)
                .ownerCost(calculator.calculateCost(ownerGbDays))
                .collabCost(calculator.calculateCost(collabGbDays))
                .guestCost(calculator.calculateCost(guestGbDays))
                .contributors(contributors)
                .build();
    }

    private List<BillingDashboardResponse.EventContributorDTO> buildEventContributorsList(
            List<StorageUsageLedgerDTO> docs,
            long totalSize,
            BigDecimal totalSizeBd,
            Instant periodStart,
            Instant effectivePeriodEnd,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {

        Map<String, List<StorageUsageLedgerDTO>> grouped = docs.stream()
                .collect(Collectors.groupingBy(d ->
                        d.uploaderUserId() != null && !d.uploaderUserId().isBlank() ? d.uploaderUserId() : "unknown"));

        List<BillingDashboardResponse.EventContributorDTO> contributors = new ArrayList<>();
        for (Map.Entry<String, List<StorageUsageLedgerDTO>> ce : grouped.entrySet()) {
            String cUserId = ce.getKey();
            List<StorageUsageLedgerDTO> cDocs = ce.getValue();
            String rawName = cDocs.stream()
                    .map(StorageUsageLedgerDTO::uploaderName)
                    .filter(n -> n != null && !n.isBlank())
                    .findFirst()
                    .orElse(null);
            UserIntegrationService.UserProfileDTO profile =
                    userIntegrationService.resolveUser(cUserId, rawName, requestProfiles);
            String cRole = cDocs.stream()
                    .map(StorageUsageLedgerDTO::uploaderRole)
                    .filter(Objects::nonNull)
                    .map(Enum::name)
                    .findFirst()
                    .orElse("OWNER");

            long cBytes = cDocs.stream().mapToLong(d -> d.sizeBytes() != null ? d.sizeBytes() : 0L).sum();
            BigDecimal cGbDays = cDocs.stream()
                    .map(d -> toClampedGbDays(d, periodStart, effectivePeriodEnd))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cShare = totalSize > 0 ? percent(cBytes, totalSizeBd) : BigDecimal.ZERO;

            contributors.add(BillingDashboardResponse.EventContributorDTO.builder()
                    .userId(cUserId)
                    .displayName(profile.displayName())
                    .avatarUrl(profile.avatarUrl())
                    .role(cRole)
                    .fileCount(cDocs.size())
                    .storageBytes(cBytes)
                    .sharePercent(cShare)
                    .cost(calculator.calculateCost(cGbDays))
                    .build());
        }
        contributors.sort((a, b) -> Long.compare(b.storageBytes(), a.storageBytes()));
        return contributors;
    }

    private void enrichSingleEventDocs(String eventId, List<StorageUsageLedgerDTO> entries, List<StorageUsageLedgerDTO> target) {
        try {
            Map<String, Object> details = eventServiceClient.getEventDetails(eventId);
            if (details == null) {
                return;
            }
            Set<String> refIds = new HashSet<>();
            if (details.get("coverImageId") instanceof String coverId && !coverId.isBlank()) {
                refIds.add(coverId);
            }
            if (details.get("mediaIds") instanceof Collection<?> mediaIds) {
                mediaIds.stream().filter(String.class::isInstance).map(String.class::cast).forEach(refIds::add);
            }
            for (StorageUsageLedgerDTO d : entries) {
                if (d.domainRefId() != null && refIds.contains(d.domainRefId())) {
                    target.add(d);
                }
            }
        } catch (FeignException.NotFound ex) {
            log.debug("Event {} not found when enriching contributors", eventId);
        } catch (Exception ex) {
            log.warn("EventService error when enriching contributors for event {}: {}", eventId, ex.getMessage());
            throw new UpstreamServiceException("EventService unavailable while loading event contributors", ex);
        }
    }

    @Override
    public List<Map<String, Object>> fetchUserEvents(String userId) {
        if (userId == null || userId.isBlank()) {
            return List.of();
        }
        try {
            List<Map<String, Object>> events = eventServiceClient.getUserEvents(userId);
            return events != null ? events : List.of();
        } catch (FeignException.NotFound ex) {
            return List.of();
        } catch (Exception ex) {
            log.warn("Failed to fetch user events from EventService: {}", ex.getMessage());
            throw new UpstreamServiceException("EventService unavailable while fetching user events", ex);
        }
    }

    private void preWarmProfiles(
            List<StorageUsageLedgerDTO> docs,
            Map<String, UserIntegrationService.UserProfileDTO> requestProfiles) {
        if (docs == null || docs.isEmpty() || requestProfiles == null) {
            return;
        }
        List<UserIntegrationService.UserLookupKey> keys = docs.stream()
                .filter(d -> (d.uploaderUserId() != null && !d.uploaderUserId().isBlank())
                        || (d.uploaderName() != null && !d.uploaderName().isBlank()))
                .map(d -> new UserIntegrationService.UserLookupKey(d.uploaderUserId(), d.uploaderName()))
                .toList();
        userIntegrationService.preResolveUsers(keys, requestProfiles, billingTaskExecutor);
    }

    private EventMetadata toEventMetadata(Map<String, Object> raw) {
        if (raw == null || !(raw.get("id") instanceof String eventId) || eventId.isBlank()) {
            return null;
        }
        String title = raw.get("title") instanceof String t && !t.isBlank() ? t : "Event " + eventId;
        String visibility = raw.get("visibility") instanceof String v && !v.isBlank() ? v : "PUBLIC";
        String coverId = raw.get("coverImageId") instanceof String c && !c.isBlank() ? c : null;
        Set<String> mediaIds = new HashSet<>();
        if (raw.get("mediaIds") instanceof Collection<?> ids) {
            ids.stream().filter(String.class::isInstance).map(String.class::cast).forEach(mediaIds::add);
        }
        return new EventMetadata(eventId, title, visibility, coverId, mediaIds);
    }

    private void linkDocsByRef(
            Map<String, List<StorageUsageLedgerDTO>> byDomainRefId,
            Map<String, List<StorageUsageLedgerDTO>> grouped,
            Map<String, Set<String>> seenKeysByEvent,
            String eventId,
            String refId) {
        List<StorageUsageLedgerDTO> matched = byDomainRefId.get(refId);
        if (matched != null) {
            for (StorageUsageLedgerDTO doc : matched) {
                addUniqueToGroup(grouped, seenKeysByEvent, eventId, doc);
            }
        }
    }

    private void addUniqueToGroup(
            Map<String, List<StorageUsageLedgerDTO>> grouped,
            Map<String, Set<String>> seenKeysByEvent,
            String eventId,
            StorageUsageLedgerDTO doc) {
        String key = doc.domainRefId() != null ? doc.domainRefId() : doc.id();
        Set<String> seen = seenKeysByEvent.computeIfAbsent(eventId, k -> new HashSet<>());
        if (key != null && seen.add(key)) {
            grouped.computeIfAbsent(eventId, k -> new ArrayList<>()).add(doc);
        }
    }

    private boolean isEventDomain(StorageUsageLedgerDTO doc) {
        return doc.domain() == MediaDomain.EVENTS
                || doc.domain() == MediaDomain.EVENT_COVER
                || doc.classificationTag() == ClassificationTag.EVENT_MEDIA
                || doc.classificationTag() == ClassificationTag.EVENT_COVER;
    }

    private boolean isCover(StorageUsageLedgerDTO doc) {
        return doc.classificationTag() == ClassificationTag.EVENT_COVER || doc.domain() == MediaDomain.EVENT_COVER;
    }

    private String findCoverMediaId(List<StorageUsageLedgerDTO> docs) {
        return docs.stream().filter(this::isCover).map(StorageUsageLedgerDTO::domainRefId).findFirst().orElse(null);
    }

    private BigDecimal toClampedGbDays(StorageUsageLedgerDTO doc, Instant periodStart, Instant effectivePeriodEnd) {
        return BigDecimal.valueOf(
                billingCycleResolver.calculateClampedGbDays(
                        doc.sizeBytes(), doc.startAt(), doc.endAt(), periodStart, effectivePeriodEnd))
                .setScale(6, RoundingMode.HALF_UP);
    }

    private BigDecimal percent(long part, BigDecimal totalBd) {
        return BigDecimal.valueOf(part).multiply(BigDecimal.valueOf(100)).divide(totalBd, 1, RoundingMode.HALF_UP);
    }
}
