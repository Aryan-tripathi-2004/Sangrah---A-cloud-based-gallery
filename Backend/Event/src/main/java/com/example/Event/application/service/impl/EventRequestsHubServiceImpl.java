package com.example.Event.application.service.impl;

import com.example.Event.api.dto.response.RequestsHubResponses;
import com.example.Event.application.service.interfaces.IEventRequestsHubService;
import com.example.Event.infrastructure.client.UserIntegrationService;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventStatus;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.AggregationOptions;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class EventRequestsHubServiceImpl implements IEventRequestsHubService {

    private static final int DEFAULT_PAGE_SIZE = 100;
    private static final int MAX_PAGE_SIZE = 200;
    private static final int MAX_PREVIEW_ITEMS_PER_GROUP = 50;

    private static final String EVENTS_COLLECTION = "events";
    private static final String ACCESS_REQUEST_COLLECTION = "event_access_requests";
    private static final String MEDIA_APPROVAL_COLLECTION = "event_media_approvals";

    private static final List<String> PROCESSED_ACCESS_STATUS_NAMES =
            List.of(ApprovalStatus.APPROVED.name(), ApprovalStatus.REJECTED.name(), ApprovalStatus.REVOKED.name());
    private static final List<String> ALL_SUMMARY_ACCESS_STATUS_NAMES =
            List.of(ApprovalStatus.PENDING.name(), ApprovalStatus.APPROVED.name(),
                    ApprovalStatus.REJECTED.name(), ApprovalStatus.REVOKED.name());
    private static final List<String> PROCESSED_MEDIA_STATUS_NAMES =
            List.of(ApprovalStatus.APPROVED.name(), ApprovalStatus.REJECTED.name());
    private static final UserIntegrationService.UserProfile FALLBACK_PROFILE =
            new UserIntegrationService.UserProfile("unknown", "User", null, null, null);

    private final EventRepository eventRepository;
    private final MongoTemplate mongoTemplate;
    private final UserIntegrationService userIntegrationService;

    @Override
    public RequestsHubResponses.Summary getSummary(String callerUserId) {
        if (callerUserId == null || callerUserId.isBlank()) {
            return new RequestsHubResponses.Summary(0L, 0L, 0L, 0L);
        }

        // Scope authorization inside MongoDB via $lookup so no unbounded event ID list is loaded into memory.
        Document accessCounts = runSummaryAggregation(
                ACCESS_REQUEST_COLLECTION,
                new Document("status", new Document("$in", ALL_SUMMARY_ACCESS_STATUS_NAMES)),
                callerUserId,
                false,
                new Document("$eq", List.of("$status", ApprovalStatus.PENDING.name())),
                new Document("$in", List.of("$status", PROCESSED_ACCESS_STATUS_NAMES)));

        Document mediaCounts = runSummaryAggregation(
                MEDIA_APPROVAL_COLLECTION,
                new Document("$or", List.of(
                        new Document("status", ApprovalStatus.PENDING.name()).append("deletedAt", null),
                        new Document("status", new Document("$in", PROCESSED_MEDIA_STATUS_NAMES))
                                .append("reviewedAt", new Document("$ne", null)))),
                callerUserId,
                true,
                new Document("$and", List.of(
                        new Document("$eq", List.of("$status", ApprovalStatus.PENDING.name())),
                        new Document("$eq", Arrays.asList(new Document("$ifNull", Arrays.asList("$deletedAt", null)), null)))),
                new Document("$and", List.of(
                        new Document("$in", List.of("$status", PROCESSED_MEDIA_STATUS_NAMES)),
                        new Document("$ne", Arrays.asList(new Document("$ifNull", Arrays.asList("$reviewedAt", null)), null)))));

        long pendingAccess = readLong(accessCounts, "pending");
        long processedAccess = readLong(accessCounts, "processed");
        long pendingMedia = readLong(mediaCounts, "pending");
        long processedMedia = readLong(mediaCounts, "processed");

        return new RequestsHubResponses.Summary(
                pendingAccess, pendingMedia, pendingAccess + pendingMedia, processedAccess + processedMedia);
    }

    @Override
    public List<RequestsHubResponses.PendingAccessItem> getPendingAccessRequests(
            String callerUserId, String eventId, int page, int size) {
        if (callerUserId == null || callerUserId.isBlank()) {
            return List.of();
        }
        int safePage = clampPage(page);
        int safeSize = clampSize(size);
        long skip = (long) safePage * safeSize;

        List<AggregationOperation> ops = new ArrayList<>();
        Document matchDoc = new Document("status", ApprovalStatus.PENDING.name());
        String knownTitle = null;

        if (eventId != null && !eventId.isBlank()) {
            Optional<EventDocument> authorized = findAuthorizedEvent(eventId, callerUserId, false);
            if (authorized.isEmpty()) {
                return List.of();
            }
            knownTitle = safeTitle(authorized.get().getTitle());
            matchDoc.append("eventId", eventId);
        }

        ops.add(rawStage("$match", matchDoc));
        ops.add(rawStage("$sort", new Document("requestedAt", -1).append("_id", 1)));
        if (knownTitle == null) {
            ops.add(rawStage("$lookup", buildAuthorizedEventLookup(callerUserId, false)));
            ops.add(rawStage("$unwind", "$_event"));
        }
        ops.add(rawStage("$skip", skip));
        ops.add(rawStage("$limit", safeSize));
        ops.add(rawStage("$project", new Document("_id", 0)
                .append("requestId", new Document("$toString", "$_id"))
                .append("eventId", "$eventId")
                .append("eventTitle", knownTitle != null ? new Document("$literal", knownTitle) : "$_event.title")
                .append("requesterUserId", "$requesterUserId")
                .append("message", "$message")
                .append("requestedAt", "$requestedAt")));

        Aggregation aggregation = Aggregation.newAggregation(ops)
                .withOptions(AggregationOptions.builder().allowDiskUse(true).build());
        List<Document> pageDocs = mongoTemplate
                .aggregate(aggregation, ACCESS_REQUEST_COLLECTION, Document.class)
                .getMappedResults();
        if (pageDocs.isEmpty()) {
            return List.of();
        }

        Set<String> requesterIds = new LinkedHashSet<>();
        for (Document doc : pageDocs) {
            String requesterId = doc.getString("requesterUserId");
            if (requesterId != null && !requesterId.isBlank()) {
                requesterIds.add(requesterId);
            }
        }
        Map<String, UserIntegrationService.UserProfile> profiles =
                requesterIds.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(requesterIds);

        List<RequestsHubResponses.PendingAccessItem> items = new ArrayList<>(pageDocs.size());
        for (Document doc : pageDocs) {
            String requesterId = doc.getString("requesterUserId");
            UserIntegrationService.UserProfile profile = profiles.getOrDefault(requesterId, FALLBACK_PROFILE);
            items.add(new RequestsHubResponses.PendingAccessItem(
                    doc.getString("requestId"),
                    doc.getString("eventId"),
                    safeTitle(doc.getString("eventTitle")),
                    requesterId,
                    profile.displayName(),
                    profile.email(),
                    profile.username(),
                    profile.avatarUrl(),
                    doc.getString("message"),
                    toInstant(doc.get("requestedAt"))));
        }
        return items;
    }

    @Override
    public List<RequestsHubResponses.PendingMediaUploaderGroup> getPendingMediaRequests(
            String callerUserId, String eventId, int page, int size) {
        if (callerUserId == null || callerUserId.isBlank()) {
            return List.of();
        }
        int safePage = clampPage(page);
        int safeSize = clampSize(size);
        long skip = (long) safePage * safeSize;

        Document matchDoc = new Document("status", ApprovalStatus.PENDING.name())
                .append("deletedAt", null);
        String knownTitle = null;

        if (eventId != null && !eventId.isBlank()) {
            Optional<EventDocument> authorized = findAuthorizedEvent(eventId, callerUserId, true);
            if (authorized.isEmpty()) {
                return List.of();
            }
            knownTitle = safeTitle(authorized.get().getTitle());
            matchDoc.append("eventId", eventId);
        }

        // Stage 1: page compact (eventId, uploaderKey) group headers with exact counts (never $push all items).
        List<AggregationOperation> headerOps = new ArrayList<>();
        headerOps.add(rawStage("$match", matchDoc));
        if (knownTitle == null) {
            headerOps.add(rawStage("$lookup", buildAuthorizedEventLookup(callerUserId, true)));
            headerOps.add(rawStage("$unwind", "$_event"));
        }
        headerOps.add(rawStage("$project", new Document("eventId", 1)
                .append("createdAt", 1)
                .append("eventTitle", knownTitle != null ? new Document("$literal", knownTitle) : "$_event.title")
                .append("uploaderKey", uploaderKeyExpr())));
        headerOps.add(rawStage("$group", new Document("_id", new Document("eventId", "$eventId").append("uploaderKey", "$uploaderKey"))
                .append("eventTitle", new Document("$first", "$eventTitle"))
                .append("latestCreatedAt", new Document("$max", "$createdAt"))
                .append("totalCount", new Document("$sum", 1))));
        headerOps.add(rawStage("$sort", new Document("latestCreatedAt", -1)
                .append("_id.eventId", 1)
                .append("_id.uploaderKey", 1)));
        headerOps.add(rawStage("$skip", skip));
        headerOps.add(rawStage("$limit", safeSize));

        Aggregation headerAgg = Aggregation.newAggregation(headerOps)
                .withOptions(AggregationOptions.builder().allowDiskUse(true).build());
        List<Document> groupHeaders = mongoTemplate
                .aggregate(headerAgg, MEDIA_APPROVAL_COLLECTION, Document.class)
                .getMappedResults();
        if (groupHeaders.isEmpty()) {
            return List.of();
        }

        // Stage 2: fetch bounded newest preview items per paged group in a single $topN aggregation.
        Map<String, List<RequestsHubResponses.PendingMediaItem>> itemsByGroupKey =
                fetchBoundedGroupItems(groupHeaders);

        Set<String> uploaderIds = new LinkedHashSet<>();
        for (Document header : groupHeaders) {
            Document groupId = header.get("_id", Document.class);
            if (groupId != null) {
                String uploaderId = groupId.getString("uploaderKey");
                if (uploaderId != null && !uploaderId.isBlank() && !"unknown".equals(uploaderId)) {
                    uploaderIds.add(uploaderId);
                }
            }
        }
        Map<String, UserIntegrationService.UserProfile> profiles =
                uploaderIds.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(uploaderIds);

        List<RequestsHubResponses.PendingMediaUploaderGroup> result = new ArrayList<>(groupHeaders.size());
        for (Document header : groupHeaders) {
            Document groupId = header.get("_id", Document.class);
            if (groupId == null) {
                continue;
            }
            String groupEventId = groupId.getString("eventId");
            String uploaderId = groupId.getString("uploaderKey");
            if (uploaderId == null || uploaderId.isBlank()) {
                uploaderId = "unknown";
            }
            String mapKey = groupEventId + "::" + uploaderId;
            List<RequestsHubResponses.PendingMediaItem> items = itemsByGroupKey.getOrDefault(mapKey, List.of());
            int totalCount = (int) Math.min(Integer.MAX_VALUE, readLong(header, "totalCount"));
            UserIntegrationService.UserProfile profile = profiles.getOrDefault(uploaderId, FALLBACK_PROFILE);
            result.add(new RequestsHubResponses.PendingMediaUploaderGroup(
                    groupEventId,
                    safeTitle(header.getString("eventTitle")),
                    uploaderId,
                    profile.displayName(),
                    profile.avatarUrl(),
                    totalCount,
                    items));
        }
        return result;
    }

    @Override
    public List<RequestsHubResponses.ProcessedItem> getProcessedRequests(
            String callerUserId, String kind, int page, int size) {
        if (callerUserId == null || callerUserId.isBlank()) {
            return List.of();
        }
        boolean includeAccess = kind == null || kind.isBlank() || "ALL".equalsIgnoreCase(kind) || "ACCESS".equalsIgnoreCase(kind);
        boolean includeMedia = kind == null || kind.isBlank() || "ALL".equalsIgnoreCase(kind) || "MEDIA".equalsIgnoreCase(kind);
        if (!includeAccess && !includeMedia) {
            return List.of();
        }

        int safePage = clampPage(page);
        int safeSize = clampSize(size);
        long skip = (long) safePage * safeSize;

        List<AggregationOperation> ops = new ArrayList<>();
        String startCollection;

        if (includeAccess) {
            startCollection = ACCESS_REQUEST_COLLECTION;
            ops.add(rawStage("$match", buildProcessedAccessMatch()));
            ops.add(rawStage("$lookup", buildAuthorizedEventLookup(callerUserId, false)));
            ops.add(rawStage("$unwind", "$_event"));
            ops.add(rawStage("$project", buildProcessedAccessProjection()));
            if (includeMedia) {
                ops.add(rawStage("$unionWith", new Document("coll", MEDIA_APPROVAL_COLLECTION)
                        .append("pipeline", List.of(
                                new Document("$match", buildProcessedMediaMatch()),
                                new Document("$lookup", buildAuthorizedEventLookup(callerUserId, true)),
                                new Document("$unwind", "$_event"),
                                new Document("$project", buildProcessedMediaProjection())))));
            }
        } else {
            startCollection = MEDIA_APPROVAL_COLLECTION;
            ops.add(rawStage("$match", buildProcessedMediaMatch()));
            ops.add(rawStage("$lookup", buildAuthorizedEventLookup(callerUserId, true)));
            ops.add(rawStage("$unwind", "$_event"));
            ops.add(rawStage("$project", buildProcessedMediaProjection()));
        }

        ops.add(rawStage("$sort", new Document("decidedAt", -1).append("kind", 1).append("docId", 1)));
        ops.add(rawStage("$skip", skip));
        ops.add(rawStage("$limit", safeSize));

        Aggregation aggregation = Aggregation.newAggregation(ops)
                .withOptions(AggregationOptions.builder().allowDiskUse(true).build());
        List<Document> pageDocs = mongoTemplate
                .aggregate(aggregation, startCollection, Document.class)
                .getMappedResults();
        if (pageDocs.isEmpty()) {
            return List.of();
        }

        Set<String> targetUserIds = new LinkedHashSet<>();
        for (Document doc : pageDocs) {
            String targetUserId = doc.getString("targetUserId");
            if (targetUserId != null && !targetUserId.isBlank()) {
                targetUserIds.add(targetUserId);
            }
        }
        Map<String, UserIntegrationService.UserProfile> profiles =
                targetUserIds.isEmpty() ? Map.of() : userIntegrationService.getUserProfiles(targetUserIds);

        List<RequestsHubResponses.ProcessedItem> result = new ArrayList<>(pageDocs.size());
        for (Document doc : pageDocs) {
            String targetUserId = doc.getString("targetUserId");
            result.add(new RequestsHubResponses.ProcessedItem(
                    doc.getString("docId"),
                    doc.getString("kind"),
                    doc.getString("eventId"),
                    safeTitle(doc.getString("eventTitle")),
                    targetUserId,
                    profiles.getOrDefault(targetUserId, FALLBACK_PROFILE).displayName(),
                    doc.getString("fileName"),
                    doc.getString("status"),
                    doc.getString("rejectionReason"),
                    toInstant(doc.get("decidedAt")),
                    doc.getString("decidedByUserId")));
        }
        return result;
    }

    private Map<String, List<RequestsHubResponses.PendingMediaItem>> fetchBoundedGroupItems(
            List<Document> groupHeaders) {
        List<Document> pairFilters = new ArrayList<>(groupHeaders.size());
        for (Document header : groupHeaders) {
            Document groupId = header.get("_id", Document.class);
            if (groupId == null) {
                continue;
            }
            String groupEventId = groupId.getString("eventId");
            String uploaderKey = groupId.getString("uploaderKey");
            if ("unknown".equals(uploaderKey) || uploaderKey == null || uploaderKey.isBlank()) {
                pairFilters.add(new Document("eventId", groupEventId)
                        .append("$or", List.of(
                                new Document("uploaderUserId", null),
                                new Document("uploaderUserId", ""))));
            } else {
                pairFilters.add(new Document("eventId", groupEventId)
                        .append("uploaderUserId", uploaderKey));
            }
        }
        if (pairFilters.isEmpty()) {
            return Map.of();
        }

        List<AggregationOperation> itemOps = List.of(
                rawStage("$match", new Document("status", ApprovalStatus.PENDING.name())
                        .append("deletedAt", null)
                        .append("$or", pairFilters)),
                rawStage("$project", new Document("eventId", 1)
                        .append("mediaId", 1)
                        .append("fileName", 1)
                        .append("mimeType", 1)
                        .append("mediaType", 1)
                        .append("createdAt", 1)
                        .append("uploaderKey", uploaderKeyExpr())),
                rawStage("$group", new Document("_id", new Document("eventId", "$eventId").append("uploaderKey", "$uploaderKey"))
                        .append("items", new Document("$topN", new Document("n", MAX_PREVIEW_ITEMS_PER_GROUP)
                                .append("sortBy", new Document("createdAt", -1).append("_id", 1))
                                .append("output", new Document("mediaId", "$mediaId")
                                        .append("fileName", "$fileName")
                                        .append("mimeType", "$mimeType")
                                        .append("mediaType", "$mediaType")
                                        .append("createdAt", "$createdAt")))))
        );

        Aggregation itemAgg = Aggregation.newAggregation(itemOps)
                .withOptions(AggregationOptions.builder().allowDiskUse(true).build());
        List<Document> itemDocs = mongoTemplate
                .aggregate(itemAgg, MEDIA_APPROVAL_COLLECTION, Document.class)
                .getMappedResults();

        Map<String, List<RequestsHubResponses.PendingMediaItem>> map = new LinkedHashMap<>();
        for (Document doc : itemDocs) {
            Document groupId = doc.get("_id", Document.class);
            if (groupId == null) {
                continue;
            }
            String mapKey = groupId.getString("eventId") + "::" + groupId.getString("uploaderKey");
            List<?> rawTuples = doc.get("items", List.class);
            List<RequestsHubResponses.PendingMediaItem> items = new ArrayList<>();
            if (rawTuples != null) {
                for (Object tupleObj : rawTuples) {
                    if (tupleObj instanceof List<?> tuple && tuple.size() >= 5) {
                        items.add(new RequestsHubResponses.PendingMediaItem(
                                asString(tuple.get(0)),
                                asString(tuple.get(1)),
                                asString(tuple.get(2)),
                                asString(tuple.get(3)),
                                toInstant(tuple.get(4))));
                    } else if (tupleObj instanceof Document itemDoc) {
                        items.add(new RequestsHubResponses.PendingMediaItem(
                                itemDoc.getString("mediaId"),
                                itemDoc.getString("fileName"),
                                itemDoc.getString("mimeType"),
                                itemDoc.getString("mediaType"),
                                toInstant(itemDoc.get("createdAt"))));
                    }
                }
            }
            map.put(mapKey, items);
        }
        return map;
    }

    private Document runSummaryAggregation(
            String collection,
            Document initialMatch,
            String callerUserId,
            boolean mediaReview,
            Document pendingCondition,
            Document processedCondition) {
        List<AggregationOperation> ops = List.of(
                rawStage("$match", initialMatch),
                rawStage("$lookup", buildAuthorizedEventLookup(callerUserId, mediaReview)),
                rawStage("$unwind", "$_event"),
                rawStage("$group", new Document("_id", null)
                        .append("pending", new Document("$sum", new Document("$cond", List.of(pendingCondition, 1, 0))))
                        .append("processed", new Document("$sum", new Document("$cond", List.of(processedCondition, 1, 0)))))
        );
        Aggregation agg = Aggregation.newAggregation(ops)
                .withOptions(AggregationOptions.builder().allowDiskUse(true).build());
        return mongoTemplate.aggregate(agg, collection, Document.class).getUniqueMappedResult();
    }

    private Document buildAuthorizedEventLookup(String callerUserId, boolean mediaReview) {
        String permissionField = mediaReview ? "canReviewMedia" : "canReviewAccessRequests";
        return new Document("from", EVENTS_COLLECTION)
                .append("let", new Document("eid", "$eventId"))
                .append("pipeline", List.of(
                        new Document("$match", new Document("$expr",
                                new Document("$eq", List.of(new Document("$toString", "$_id"), "$$eid")))
                                .append("deletedAt", null)
                                .append("status", new Document("$ne", EventStatus.DELETED.name()))
                                .append("$or", List.of(
                                        new Document("ownerUserId", callerUserId),
                                        new Document("collaborators", new Document("$elemMatch",
                                                new Document("userId", callerUserId)
                                                        .append(permissionField, true)))))),
                        new Document("$project", new Document("_id", 0).append("title", 1))))
                .append("as", "_event");
    }

    private Document uploaderKeyExpr() {
        return new Document("$cond", List.of(
                new Document("$eq", List.of(new Document("$ifNull", List.of("$uploaderUserId", "")), "")),
                "unknown",
                "$uploaderUserId"));
    }

    private Document buildProcessedAccessMatch() {
        return new Document("status", new Document("$in", PROCESSED_ACCESS_STATUS_NAMES));
    }

    private Document buildProcessedAccessProjection() {
        Document isRevoked = new Document("$eq", List.of("$status", ApprovalStatus.REVOKED.name()));
        return new Document("_id", 0)
                .append("docId", new Document("$toString", "$_id"))
                .append("kind", new Document("$literal", "ACCESS"))
                .append("eventId", "$eventId")
                .append("eventTitle", "$_event.title")
                .append("targetUserId", "$requesterUserId")
                .append("fileName", new Document("$literal", null))
                .append("status", "$status")
                .append("rejectionReason", "$rejectionReason")
                .append("decidedAt", new Document("$cond", List.of(
                        isRevoked,
                        new Document("$ifNull", List.of("$revokedAt",
                                new Document("$ifNull", List.of("$updatedAt", "$decisionAt")))),
                        new Document("$ifNull", List.of("$decisionAt",
                                new Document("$ifNull", List.of("$revokedAt", "$updatedAt")))))))
                .append("decidedByUserId", new Document("$cond", List.of(
                        isRevoked,
                        new Document("$ifNull", List.of("$revokedByUserId", "$decidedByUserId")),
                        "$decidedByUserId")));
    }

    private Document buildProcessedMediaMatch() {
        return new Document("status", new Document("$in", PROCESSED_MEDIA_STATUS_NAMES))
                .append("reviewedAt", new Document("$ne", null));
    }

    private Document buildProcessedMediaProjection() {
        return new Document("_id", 0)
                .append("docId", "$mediaId")
                .append("kind", new Document("$literal", "MEDIA"))
                .append("eventId", "$eventId")
                .append("eventTitle", "$_event.title")
                .append("targetUserId", "$uploaderUserId")
                .append("fileName", "$fileName")
                .append("status", "$status")
                .append("rejectionReason", "$rejectionReason")
                .append("decidedAt", "$reviewedAt")
                .append("decidedByUserId", "$reviewedByUserId");
    }

    private Optional<EventDocument> findAuthorizedEvent(String eventId, String userId, boolean mediaReview) {
        return eventRepository.findById(eventId)
                .filter(e -> e.getStatus() != EventStatus.DELETED && e.getDeletedAt() == null)
                .filter(e -> canReview(e, userId, mediaReview));
    }

    private boolean canReview(EventDocument event, String userId, boolean mediaReview) {
        if (userId.equals(event.getOwnerUserId())) {
            return true;
        }
        if (event.getCollaborators() == null) {
            return false;
        }
        return event.getCollaborators().stream()
                .filter(c -> userId.equals(c.getUserId()))
                .anyMatch(c -> mediaReview
                        ? Boolean.TRUE.equals(c.getCanReviewMedia())
                        : Boolean.TRUE.equals(c.getCanReviewAccessRequests()));
    }

    private AggregationOperation rawStage(String operator, Object body) {
        return context -> new Document(operator, body);
    }

    private long readLong(Document doc, String field) {
        if (doc == null) {
            return 0L;
        }
        Object value = doc.get(field);
        return value instanceof Number n ? n.longValue() : 0L;
    }

    private String asString(Object value) {
        return value != null ? value.toString() : null;
    }

    private String safeTitle(String title) {
        return title != null && !title.isBlank() ? title : "Event";
    }

    private Instant toInstant(Object raw) {
        if (raw instanceof Instant instant) {
            return instant;
        }
        if (raw instanceof Date date) {
            return date.toInstant();
        }
        if (raw instanceof String str && !str.isBlank()) {
            try {
                return Instant.parse(str);
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }

    private int clampPage(int page) {
        return Math.max(0, page);
    }

    private int clampSize(int size) {
        if (size <= 0) {
            return DEFAULT_PAGE_SIZE;
        }
        return Math.min(size, MAX_PAGE_SIZE);
    }
}
