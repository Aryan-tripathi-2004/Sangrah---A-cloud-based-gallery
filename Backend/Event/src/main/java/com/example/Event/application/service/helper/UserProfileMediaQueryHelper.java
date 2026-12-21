package com.example.Event.application.service.helper;

import com.example.Event.api.dto.response.UserEventMediaItemResponse;
import com.example.Event.api.dto.response.UserEventMediaListResponse;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventStatus;
import com.example.Event.shared.enums.EventVisibility;
import com.example.Event.shared.util.PaginationPolicy;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Pure read-only database-side aggregation for user profile media feeds so large event
 * portfolios never materialize every EventDocument into JVM memory before paging approvals.
 */
@Component
@RequiredArgsConstructor
public class UserProfileMediaQueryHelper {

    private final MongoTemplate mongoTemplate;
    private final EventMediaSupport mediaSupport;
    private final PaginationPolicy paginationPolicy;

    public UserEventMediaListResponse fetchProfileMediaPage(
            String targetUserId,
            boolean publicOnly,
            Pageable pageable) {
        Pageable bounded = paginationPolicy.clamp(pageable, null);
        int safePage = bounded.getPageNumber();
        int safeSize = bounded.getPageSize();
        long skip = (long) safePage * safeSize;

        Document matchFilter = new Document("ownerUserId", targetUserId)
                .append("deletedAt", null)
                .append("status", new Document("$ne", EventStatus.DELETED.name()));
        if (publicOnly) {
            matchFilter.append("visibility", EventVisibility.PUBLIC.name());
        }

        AggregationOperation matchEvents = ctx -> new Document("$match", matchFilter);
        AggregationOperation projectEvent = ctx -> new Document("$project", new Document()
                .append("_id", 0)
                .append("eventIdStr", new Document("$toString", "$_id"))
                .append("title", 1)
                .append("visibility", 1));
        AggregationOperation lookupMedia = ctx -> new Document("$lookup", new Document()
                .append("from", "event_media_approvals")
                .append("let", new Document("eid", "$eventIdStr"))
                .append("pipeline", List.of(
                        new Document("$match", new Document()
                                .append("$expr", new Document("$eq", List.of("$eventId", "$$eid")))
                                .append("status", ApprovalStatus.APPROVED.name())
                                .append("deletedAt", null)),
                        new Document("$project", new Document()
                                .append("_id", 1)
                                .append("eventId", 1)
                                .append("mediaId", 1)
                                .append("uploaderUserId", 1)
                                .append("fileName", 1)
                                .append("mimeType", 1)
                                .append("mediaType", 1)
                                .append("sizeBytes", 1)
                                .append("createdAt", 1))))
                .append("as", "media"));
        AggregationOperation unwindMedia = ctx -> new Document("$unwind", "$media");
        AggregationOperation projectItem = ctx -> new Document("$project", new Document()
                .append("_id", 0)
                .append("approvalId", new Document("$toString", "$media._id"))
                .append("eventId", "$media.eventId")
                .append("eventTitle", "$title")
                .append("eventVisibility", "$visibility")
                .append("mediaId", "$media.mediaId")
                .append("uploaderUserId", "$media.uploaderUserId")
                .append("fileName", "$media.fileName")
                .append("mimeType", "$media.mimeType")
                .append("mediaType", "$media.mediaType")
                .append("sizeBytes", "$media.sizeBytes")
                .append("createdAt", "$media.createdAt"));
        AggregationOperation sortItems = ctx -> new Document("$sort",
                new Document("createdAt", -1).append("approvalId", 1));
        AggregationOperation facetPage = ctx -> new Document("$facet", new Document()
                .append("items", List.of(
                        new Document("$skip", skip),
                        new Document("$limit", safeSize)))
                .append("total", List.of(new Document("$count", "count"))));

        Aggregation aggregation = Aggregation.newAggregation(
                matchEvents, projectEvent, lookupMedia, unwindMedia, projectItem, sortItems, facetPage);

        AggregationResults<Document> results = mongoTemplate.aggregate(
                aggregation, EventDocument.class, Document.class);
        Document facetResult = results.getUniqueMappedResult();
        if (facetResult == null) {
            return new UserEventMediaListResponse(List.of(), safePage, safeSize, 0L, 0, false);
        }

        long total = extractFacetTotal(facetResult);
        List<Document> rawItems = facetResult.getList("items", Document.class, List.of());
        List<UserEventMediaItemResponse> items = new ArrayList<>(rawItems.size());

        for (Document doc : rawItems) {
            items.add(mapRow(doc));
        }

        int totalPages = total == 0L ? 0 : (int) Math.ceil((double) total / safeSize);
        boolean hasMore = skip + items.size() < total;
        return new UserEventMediaListResponse(items, safePage, safeSize, total, totalPages, hasMore);
    }

    private long extractFacetTotal(Document facetResult) {
        List<Document> totalList = facetResult.getList("total", Document.class, List.of());
        if (totalList.isEmpty()) {
            return 0L;
        }
        Number count = totalList.get(0).get("count", Number.class);
        return count != null ? count.longValue() : 0L;
    }

    private UserEventMediaItemResponse mapRow(Document doc) {
        String mediaId = doc.getString("mediaId");
        String eventId = doc.getString("eventId");
        String eventTitle = doc.getString("eventTitle");
        String visRaw = doc.getString("eventVisibility");
        EventVisibility visibility = visRaw != null ? EventVisibility.valueOf(visRaw) : null;
        String uploaderUserId = doc.getString("uploaderUserId");
        String fileName = doc.getString("fileName");
        String mimeType = doc.getString("mimeType");
        String mediaType = doc.getString("mediaType");
        Number sizeNum = doc.get("sizeBytes", Number.class);
        Long sizeBytes = sizeNum != null ? sizeNum.longValue() : null;
        Instant createdAt = toInstant(doc.get("createdAt"));

        String resolvedType = mediaSupport.detectIsVideo(mediaType, mimeType, fileName) ? "VIDEO" : "IMAGE";
        return new UserEventMediaItemResponse(
                mediaId,
                mediaId,
                eventId,
                eventTitle,
                visibility,
                uploaderUserId,
                fileName,
                mimeType,
                resolvedType,
                sizeBytes,
                createdAt != null ? createdAt.toString() : null);
    }

    private Instant toInstant(Object raw) {
        if (raw instanceof Instant instant) {
            return instant;
        }
        if (raw instanceof Date date) {
            return date.toInstant();
        }
        return null;
    }
}
