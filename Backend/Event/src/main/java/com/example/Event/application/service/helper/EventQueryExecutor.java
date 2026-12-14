package com.example.Event.application.service.helper;

import com.example.Event.infrastructure.persistence.document.EventAccessRequestDocument;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.shared.enums.ApprovalStatus;
import com.example.Event.shared.enums.EventScope;
import com.example.Event.shared.enums.EventStatus;
import com.example.Event.shared.enums.EventVisibility;
import lombok.RequiredArgsConstructor;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Executes filtered, sorted, and database-paginated Event queries using an extensible
 * scope-strategy registry. Requester access statuses are fetched strictly for the current page,
 * and both PENDING_REQUESTS and requester accessStatus filters run 100% database-side via
 * $lookup + $facet aggregations (zero unbounded eventId lists in JVM memory).
 */
@Component
@RequiredArgsConstructor
public class EventQueryExecutor {

    private static final int MAX_PAGE_SIZE = 100;

    @FunctionalInterface
    private interface ScopeCriteriaStrategy {
        Criteria build(EventQueryContext context);
    }

    private record EventQueryContext(String userId, boolean authenticated, EventVisibility visibility) {}

    public record EventQueryResult(Page<EventDocument> page, Map<String, String> requesterStatusMap) {}

    private final MongoTemplate mongoTemplate;
    private final EventAccessRequestRepository accessRequestRepository;

    private final Map<EventScope, ScopeCriteriaStrategy> scopeStrategies = buildScopeStrategies();

    public EventQueryResult executePagedQuery(
            String userId,
            EventScope scope,
            EventVisibility visibility,
            String accessStatus,
            String search,
            String sort,
            Pageable pageable) {
        EventScope targetScope = scope != null ? scope : EventScope.GLOBAL;
        boolean authenticated = userId != null && !userId.isBlank();
        Pageable boundedPageable = resolveBoundedPageable(pageable);

        if (requiresAuthentication(targetScope) && !authenticated) {
            return new EventQueryResult(Page.empty(boundedPageable), Map.of());
        }

        List<Criteria> baseCriteria = new ArrayList<>();
        if (targetScope == EventScope.PENDING_REQUESTS) {
            baseCriteria.add(new Criteria().andOperator(
                    activeEventCriteria(),
                    Criteria.where("ownerUserId").is(userId)));
        } else {
            ScopeCriteriaStrategy strategy = scopeStrategies.getOrDefault(
                    targetScope, scopeStrategies.get(EventScope.GLOBAL));
            Criteria scopeCriteria = strategy.build(new EventQueryContext(userId, authenticated, visibility));
            if (scopeCriteria == null) {
                return new EventQueryResult(Page.empty(boundedPageable), Map.of());
            }
            baseCriteria.add(scopeCriteria);
        }

        if (visibility != null) {
            baseCriteria.add(Criteria.where("visibility").is(visibility));
        }

        if (search != null && !search.isBlank()) {
            String escapedPattern = Pattern.quote(search.trim());
            baseCriteria.add(new Criteria().orOperator(
                    Criteria.where("title").regex(escapedPattern, "i"),
                    Criteria.where("description").regex(escapedPattern, "i")));
        }

        String normalizedAccess = (accessStatus != null && !accessStatus.isBlank())
                ? accessStatus.trim().toUpperCase(Locale.ROOT)
                : null;
        boolean requiresRequesterLookup = false;

        if (normalizedAccess != null) {
            if (!authenticated) {
                Criteria anonAccess = "APPROVED".equals(normalizedAccess)
                        ? Criteria.where("visibility").is(EventVisibility.PUBLIC)
                        : ("NONE".equals(normalizedAccess) ? Criteria.where("visibility").ne(EventVisibility.PUBLIC) : null);
                if (anonAccess == null) {
                    return new EventQueryResult(Page.empty(boundedPageable), Map.of());
                }
                baseCriteria.add(anonAccess);
            } else if ("OWNER".equals(normalizedAccess)) {
                baseCriteria.add(Criteria.where("ownerUserId").is(userId));
            } else if ("COLLABORATOR".equals(normalizedAccess)) {
                baseCriteria.add(new Criteria().andOperator(
                        Criteria.where("ownerUserId").ne(userId),
                        Criteria.where("collaborators.userId").is(userId)));
            } else if (isSupportedRequesterAccessFilter(normalizedAccess)) {
                requiresRequesterLookup = true;
            } else {
                return new EventQueryResult(Page.empty(boundedPageable), Map.of());
            }
        }

        Criteria combined = baseCriteria.size() == 1
                ? baseCriteria.get(0)
                : new Criteria().andOperator(baseCriteria.toArray(Criteria[]::new));

        Sort.Direction direction = "oldest".equalsIgnoreCase(sort) ? Sort.Direction.ASC : Sort.Direction.DESC;
        Sort deterministicSort = Sort.by(
                new Sort.Order(direction, "createdAt"),
                Sort.Order.asc("_id"));

        boolean needsPendingLookup = targetScope == EventScope.PENDING_REQUESTS;
        Page<EventDocument> docPage = (needsPendingLookup || requiresRequesterLookup)
                ? executeAggregationPagedQuery(
                        combined, userId, needsPendingLookup, requiresRequesterLookup ? normalizedAccess : null,
                        direction, boundedPageable)
                : executeStandardPagedQuery(combined, deterministicSort, boundedPageable);

        Map<String, String> pageStatuses = authenticated
                ? loadRequesterStatusMapForPage(userId, docPage.getContent())
                : Map.of();

        return new EventQueryResult(docPage, pageStatuses);
    }

    private boolean isSupportedRequesterAccessFilter(String normalizedAccess) {
        if ("APPROVED".equals(normalizedAccess) || "NONE".equals(normalizedAccess)) {
            return true;
        }
        try {
            ApprovalStatus.valueOf(normalizedAccess);
            return true;
        } catch (IllegalArgumentException ignored) {
            return false;
        }
    }

    private Page<EventDocument> executeStandardPagedQuery(
            Criteria combined,
            Sort deterministicSort,
            Pageable boundedPageable) {
        if (boundedPageable.isUnpaged()) {
            Query query = Query.query(combined).with(deterministicSort);
            List<EventDocument> items = mongoTemplate.find(query, EventDocument.class);
            return new PageImpl<>(items);
        }

        long total = mongoTemplate.count(Query.query(combined), EventDocument.class);
        if (total == 0L || (long) boundedPageable.getPageNumber() * boundedPageable.getPageSize() >= total) {
            return new PageImpl<>(List.of(), boundedPageable, total);
        }

        Query pagedQuery = Query.query(combined)
                .with(PageRequest.of(boundedPageable.getPageNumber(), boundedPageable.getPageSize(), deterministicSort));
        List<EventDocument> docs = mongoTemplate.find(pagedQuery, EventDocument.class);
        return new PageImpl<>(docs, boundedPageable, total);
    }

    private Page<EventDocument> executeAggregationPagedQuery(
            Criteria combined,
            String userId,
            boolean requirePendingRequests,
            String accessStatusFilter,
            Sort.Direction direction,
            Pageable boundedPageable) {
        int sortDir = direction == Sort.Direction.ASC ? 1 : -1;
        List<AggregationOperation> stages = new ArrayList<>();
        stages.add(ctx -> new Document("$match", combined.getCriteriaObject()));
        stages.add(ctx -> new Document("$addFields",
                new Document("eventIdStr", new Document("$toString", "$_id"))));

        if (requirePendingRequests) {
            stages.add(ctx -> new Document("$lookup", new Document()
                    .append("from", "event_access_requests")
                    .append("let", new Document("eid", "$eventIdStr"))
                    .append("pipeline", List.of(
                            new Document("$match", new Document()
                                    .append("$expr", new Document("$eq", List.of("$eventId", "$$eid")))
                                    .append("status", ApprovalStatus.PENDING.name())),
                            new Document("$limit", 1),
                            new Document("$project", new Document("_id", 1))))
                    .append("as", "pendingReqs")));
            stages.add(ctx -> new Document("$match",
                    new Document("pendingReqs", new Document("$ne", List.of()))));
        }

        if (accessStatusFilter != null) {
            stages.add(ctx -> new Document("$lookup", new Document()
                    .append("from", "event_access_requests")
                    .append("let", new Document("eid", "$eventIdStr"))
                    .append("pipeline", List.of(
                            new Document("$match", new Document()
                                    .append("$expr", new Document("$eq", List.of("$eventId", "$$eid")))
                                    .append("requesterUserId", userId)),
                            new Document("$limit", 1),
                            new Document("$project", new Document("_id", 0).append("status", 1))))
                    .append("as", "myReqs")));
            stages.add(ctx -> new Document("$addFields",
                    new Document("myReqStatus", new Document("$ifNull",
                            List.of(new Document("$arrayElemAt", List.of("$myReqs.status", 0)), "")))));
            Criteria accessStageCriteria = buildAccessStageCriteria(userId, accessStatusFilter);
            stages.add(ctx -> new Document("$match", accessStageCriteria.getCriteriaObject()));
        }

        stages.add(ctx -> new Document("$project",
                new Document("pendingReqs", 0)
                        .append("myReqs", 0)
                        .append("myReqStatus", 0)
                        .append("eventIdStr", 0)));

        AggregationOperation sortStage = ctx -> new Document("$sort",
                new Document("createdAt", sortDir).append("_id", 1));

        if (boundedPageable.isUnpaged()) {
            stages.add(sortStage);
            Aggregation aggregation = Aggregation.newAggregation(stages);
            List<EventDocument> docs = mongoTemplate.aggregate(aggregation, EventDocument.class, EventDocument.class)
                    .getMappedResults();
            return new PageImpl<>(docs);
        }

        long skip = (long) boundedPageable.getPageNumber() * boundedPageable.getPageSize();
        stages.add(ctx -> new Document("$facet", new Document()
                .append("items", List.of(
                        sortStage.toDocument(ctx),
                        new Document("$skip", skip),
                        new Document("$limit", boundedPageable.getPageSize())))
                .append("total", List.of(new Document("$count", "count")))));

        Aggregation aggregation = Aggregation.newAggregation(stages);
        AggregationResults<Document> results = mongoTemplate.aggregate(
                aggregation, EventDocument.class, Document.class);
        Document facetResult = results.getUniqueMappedResult();
        if (facetResult == null) {
            return Page.empty(boundedPageable);
        }

        List<Document> totalList = facetResult.getList("total", Document.class, List.of());
        long total = totalList.isEmpty() ? 0L : totalList.get(0).get("count", Number.class).longValue();
        List<Document> rawDocs = facetResult.getList("items", Document.class, List.of());
        List<EventDocument> mappedDocs = rawDocs.stream()
                .map(raw -> mongoTemplate.getConverter().read(EventDocument.class, raw))
                .toList();
        return new PageImpl<>(mappedDocs, boundedPageable, total);
    }

    private Criteria buildAccessStageCriteria(String userId, String normalizedAccess) {
        if ("APPROVED".equals(normalizedAccess)) {
            return new Criteria().orOperator(
                    Criteria.where("ownerUserId").is(userId),
                    Criteria.where("collaborators.userId").is(userId),
                    Criteria.where("visibility").is(EventVisibility.PUBLIC),
                    Criteria.where("myReqStatus").is(ApprovalStatus.APPROVED.name()));
        }

        Criteria nonPrivilegedPublicExcluded = new Criteria().andOperator(
                Criteria.where("ownerUserId").ne(userId),
                Criteria.where("collaborators.userId").ne(userId),
                Criteria.where("visibility").ne(EventVisibility.PUBLIC));

        if ("NONE".equals(normalizedAccess)) {
            return new Criteria().andOperator(
                    nonPrivilegedPublicExcluded,
                    Criteria.where("myReqStatus").is(""));
        }

        return new Criteria().andOperator(
                nonPrivilegedPublicExcluded,
                Criteria.where("myReqStatus").is(normalizedAccess));
    }

    private Map<EventScope, ScopeCriteriaStrategy> buildScopeStrategies() {
        Map<EventScope, ScopeCriteriaStrategy> strategies = new EnumMap<>(EventScope.class);
        strategies.put(EventScope.DELETED, ctx -> new Criteria().andOperator(
                Criteria.where("ownerUserId").is(ctx.userId()),
                new Criteria().orOperator(
                        Criteria.where("status").is(EventStatus.DELETED),
                        Criteria.where("deletedAt").ne(null))));
        strategies.put(EventScope.MY_EVENTS, ctx -> new Criteria().andOperator(
                activeEventCriteria(),
                Criteria.where("ownerUserId").is(ctx.userId())));
        strategies.put(EventScope.COLLABORATING, ctx -> new Criteria().andOperator(
                activeEventCriteria(),
                Criteria.where("ownerUserId").ne(ctx.userId()),
                Criteria.where("collaborators.userId").is(ctx.userId())));
        strategies.put(EventScope.GLOBAL, this::buildGlobalScopeCriteria);
        return Map.copyOf(strategies);
    }

    private Criteria buildGlobalScopeCriteria(EventQueryContext ctx) {
        if (ctx.visibility() == EventVisibility.PRIVATE) {
            if (!ctx.authenticated()) {
                return null;
            }
            return new Criteria().andOperator(
                    activeEventCriteria(),
                    Criteria.where("visibility").is(EventVisibility.PRIVATE),
                    new Criteria().orOperator(
                            Criteria.where("ownerUserId").is(ctx.userId()),
                            Criteria.where("collaborators.userId").is(ctx.userId())));
        }

        if (!ctx.authenticated()) {
            return new Criteria().andOperator(
                    activeEventCriteria(),
                    Criteria.where("visibility").in(EventVisibility.PUBLIC, EventVisibility.PROTECTED));
        }

        return new Criteria().andOperator(
                activeEventCriteria(),
                new Criteria().orOperator(
                        Criteria.where("visibility").in(EventVisibility.PUBLIC, EventVisibility.PROTECTED),
                        Criteria.where("ownerUserId").is(ctx.userId()),
                        Criteria.where("collaborators.userId").is(ctx.userId())));
    }

    private Map<String, String> loadRequesterStatusMapForPage(String userId, List<EventDocument> pageDocs) {
        if (pageDocs == null || pageDocs.isEmpty()) {
            return Map.of();
        }
        List<String> pageEventIds = pageDocs.stream()
                .map(EventDocument::getId)
                .filter(id -> id != null && !id.isBlank())
                .toList();
        if (pageEventIds.isEmpty()) {
            return Map.of();
        }
        Map<String, String> map = new HashMap<>();
        for (EventAccessRequestDocument req : accessRequestRepository.findByRequesterUserIdAndEventIdIn(userId, pageEventIds)) {
            if (req.getEventId() != null) {
                map.putIfAbsent(req.getEventId(), req.getStatus() != null ? req.getStatus().name() : "NONE");
            }
        }
        return map;
    }

    private Criteria activeEventCriteria() {
        return new Criteria().andOperator(
                Criteria.where("deletedAt").is(null),
                Criteria.where("status").ne(EventStatus.DELETED));
    }

    private boolean requiresAuthentication(EventScope scope) {
        return scope == EventScope.MY_EVENTS
                || scope == EventScope.COLLABORATING
                || scope == EventScope.DELETED
                || scope == EventScope.PENDING_REQUESTS;
    }

    private Pageable resolveBoundedPageable(Pageable pageable) {
        if (pageable == null || pageable.isUnpaged()) {
            return Pageable.unpaged();
        }
        int validPage = Math.max(0, pageable.getPageNumber());
        int validSize = Math.min(MAX_PAGE_SIZE, Math.max(1, pageable.getPageSize()));
        return PageRequest.of(validPage, validSize);
    }
}
