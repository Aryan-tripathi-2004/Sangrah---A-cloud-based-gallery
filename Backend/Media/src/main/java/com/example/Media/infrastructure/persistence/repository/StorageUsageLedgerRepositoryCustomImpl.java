package com.example.Media.infrastructure.persistence.repository;

import com.example.Media.api.dto.response.MediaActivityEntryProjection;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import com.example.Media.shared.enums.MediaType;
import com.example.Media.shared.enums.UploaderRole;
import lombok.RequiredArgsConstructor;
import org.bson.BsonNull;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.aggregation.AggregationResults;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * MongoTemplate implementation providing dynamic Criteria filtering and aggregation
 * pipelines for Storage Explorer items and Media activity logs.
 */
@Repository
@RequiredArgsConstructor
public class StorageUsageLedgerRepositoryCustomImpl implements StorageUsageLedgerRepositoryCustom {

    private static final String COLLECTION = "storage_usage_ledger";
    private final MongoTemplate mongoTemplate;

    @Override
    public Page<StorageUsageLedgerDocument> queryExplorerItems(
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
            Pageable pageable) {

        List<Criteria> criteriaList = new ArrayList<>();
        criteriaList.add(Criteria.where("userId").is(userId));

        FolderTarget target = parseFolderTarget(folder, eventId);
        addFolderAndDateCriteria(criteriaList, target, startDate, endDate);
        addAttributeCriteria(criteriaList, search, mediaType, classificationTag, customTags, minSize, maxSize);

        Criteria combined = new Criteria().andOperator(criteriaList.toArray(Criteria[]::new));
        Query query = new Query(combined);
        if (pageable.getSort().isSorted()) {
            query.with(pageable.getSort());
        } else {
            query.with(Sort.by(Sort.Order.desc("endAt"), Sort.Order.desc("startAt"), Sort.Order.desc("createdAt")));
        }

        long total = mongoTemplate.count(Query.of(query).limit(-1).skip(-1), StorageUsageLedgerDocument.class);
        query.with(pageable);
        List<StorageUsageLedgerDocument> results = mongoTemplate.find(query, StorageUsageLedgerDocument.class);

        return PageableExecutionUtils.getPage(results, pageable, () -> total);
    }

    @Override
    public Page<MediaActivityEntryProjection> queryActivityLogs(
            String userId,
            Instant startDate,
            Instant endDate,
            String pill,
            String search,
            String eventId,
            Pageable pageable) {

        Instant effectiveStart = startDate != null ? startDate : Instant.EPOCH;
        Instant effectiveEnd = endDate != null ? endDate : Instant.now();
        Date start = Date.from(effectiveStart);
        Date end = Date.from(effectiveEnd);

        List<Criteria> baseMatch = new ArrayList<>();
        baseMatch.add(Criteria.where("userId").is(userId));
        if (eventId != null && !eventId.isBlank()) {
            baseMatch.add(Criteria.where("entityRefId").is(eventId.trim()));
        }
        baseMatch.add(new Criteria().orOperator(
                Criteria.where("startAt").gte(start).lte(end),
                Criteria.where("endAt").gte(start).lte(end)
        ));

        List<AggregationOperation> ops = new ArrayList<>();
        ops.add(Aggregation.match(new Criteria().andOperator(baseMatch.toArray(Criteria[]::new))));
        ops.add(context -> buildActivityExpansionStage(start, end));
        ops.add(Aggregation.unwind("events"));
        ops.add(Aggregation.replaceRoot("events"));

        List<Criteria> postFilters = buildActivityPostFilters(pill, search);
        if (!postFilters.isEmpty()) {
            ops.add(Aggregation.match(new Criteria().andOperator(postFilters.toArray(Criteria[]::new))));
        }

        ops.add(Aggregation.sort(Sort.Direction.DESC, "timestamp"));
        ops.add(context -> new Document("$facet", new Document()
                .append("metadata", List.of(new Document("$count", "total")))
                .append("data", List.of(
                        new Document("$skip", pageable.getOffset()),
                        new Document("$limit", pageable.getPageSize())
                ))));

        Aggregation aggregation = Aggregation.newAggregation(ops);
        AggregationResults<Document> results = mongoTemplate.aggregate(aggregation, COLLECTION, Document.class);
        Document root = results.getUniqueMappedResult();

        if (root == null) {
            return new PageImpl<>(List.of(), pageable, 0L);
        }

        long total = extractFacetCount(root.getList("metadata", Document.class));
        List<Document> rawItems = root.getList("data", Document.class);
        List<MediaActivityEntryProjection> items = rawItems != null
                ? rawItems.stream().map(this::toActivityProjection).toList()
                : List.of();

        return new PageImpl<>(items, pageable, total);
    }

    private void addFolderAndDateCriteria(
            List<Criteria> list,
            FolderTarget target,
            Instant startDate,
            Instant endDate) {

        boolean isDeleted = "DELETED".equals(target.type) || "DELETED_MEDIA".equals(target.type);
        if (isDeleted) {
            list.add(Criteria.where("endAt").ne(null));
            addTimestampRangeCriteria(list, "endAt", startDate, endDate);
            return;
        }

        // Active explorer folders strictly show items uploaded in [startDate, endDate]
        // that remained active at the end of the selected period (endAt == null || endAt > endDate).
        if (endDate != null) {
            list.add(new Criteria().orOperator(
                    Criteria.where("endAt").is(null),
                    Criteria.where("endAt").gt(endDate)
            ));
        } else {
            list.add(Criteria.where("endAt").is(null));
        }
        addStrictUploadWindowCriteria(list, startDate, endDate);

        switch (target.type) {
            case "GALLERY" -> list.add(new Criteria().andOperator(
                    new Criteria().orOperator(
                            Criteria.where("domain").is("GALLERY"),
                            Criteria.where("classificationTag").is("GALLERY_MEDIA")
                    ),
                    Criteria.where("domain").ne("EVENT_COVER"),
                    Criteria.where("classificationTag").ne("EVENT_COVER")
            ));
            case "EVENT_SPECIFIC" -> list.add(Criteria.where("entityRefId").is(target.eventId));
            case "EVENTS" -> list.add(new Criteria().orOperator(
                    Criteria.where("domain").in("EVENTS", "EVENT_COVER"),
                    Criteria.where("classificationTag").in("EVENT_MEDIA", "EVENT_COVER")
            ));
            case "PROFILE_PICTURE", "PROFILE_PICTURES", "PROFILE_AVATAR" -> list.add(new Criteria().orOperator(
                    Criteria.where("domain").in("PROFILE_PICTURE", "PROFILE_AVATAR"),
                    Criteria.where("classificationTag").is("PROFILE_PICTURE")
            ));
            default -> {
                // ALL storage: no additional domain filter
            }
        }
    }

    private void addStrictUploadWindowCriteria(List<Criteria> list, Instant startDate, Instant endDate) {
        if (startDate == null && endDate == null) {
            return;
        }
        Criteria startAtRange = buildDateCriteria("startAt", startDate, endDate);
        Criteria createdAtFallback = new Criteria().andOperator(
                Criteria.where("startAt").is(null),
                buildDateCriteria("createdAt", startDate, endDate)
        );
        list.add(new Criteria().orOperator(startAtRange, createdAtFallback));
    }

    private Criteria buildDateCriteria(String field, Instant startDate, Instant endDate) {
        Criteria criteria = Criteria.where(field);
        if (startDate != null && endDate != null) {
            return criteria.gte(startDate).lte(endDate);
        }
        if (startDate != null) {
            return criteria.gte(startDate);
        }
        return criteria.lte(endDate);
    }

    private void addTimestampRangeCriteria(List<Criteria> list, String field, Instant startDate, Instant endDate) {
        if (startDate != null && endDate != null) {
            list.add(Criteria.where(field).gte(startDate).lte(endDate));
        } else if (startDate != null) {
            list.add(Criteria.where(field).gte(startDate));
        } else if (endDate != null) {
            list.add(Criteria.where(field).lte(endDate));
        }
    }

    private void addAttributeCriteria(
            List<Criteria> list,
            String search,
            String mediaType,
            String classificationTag,
            List<String> customTags,
            Long minSize,
            Long maxSize) {

        if (search != null && !search.isBlank()) {
            String safePattern = Pattern.quote(search.trim());
            list.add(new Criteria().orOperator(
                    Criteria.where("fileName").regex(safePattern, "i"),
                    Criteria.where("entityName").regex(safePattern, "i"),
                    Criteria.where("customTags").regex(safePattern, "i")
            ));
        }

        if (mediaType != null && !mediaType.isBlank() && !"ALL".equalsIgnoreCase(mediaType)) {
            list.add(Criteria.where("mediaType").is(mediaType.trim().toUpperCase(Locale.ROOT)));
        }

        if (classificationTag != null && !classificationTag.isBlank() && !"ALL".equalsIgnoreCase(classificationTag)) {
            String normalizedTag = classificationTag.trim().toUpperCase(Locale.ROOT);
            if ("EVENT_COVER".equals(normalizedTag) || "EVENT_COVERS".equals(normalizedTag) || "COVERS".equals(normalizedTag)) {
                list.add(new Criteria().orOperator(
                        Criteria.where("classificationTag").is("EVENT_COVER"),
                        Criteria.where("domain").is("EVENT_COVER")
                ));
            } else if ("EVENT_MEDIA".equals(normalizedTag)) {
                list.add(new Criteria().andOperator(
                        new Criteria().orOperator(
                                Criteria.where("classificationTag").is("EVENT_MEDIA"),
                                new Criteria().andOperator(
                                        Criteria.where("domain").is("EVENTS"),
                                        Criteria.where("classificationTag").is(null)
                                )
                        ),
                        Criteria.where("domain").ne("EVENT_COVER"),
                        Criteria.where("classificationTag").ne("EVENT_COVER")
                ));
            } else {
                list.add(Criteria.where("classificationTag").is(normalizedTag));
            }
        }

        if (customTags != null && !customTags.isEmpty()) {
            list.add(Criteria.where("customTags").in(customTags));
        }

        if (minSize != null && minSize > 0 && maxSize != null && maxSize > 0) {
            list.add(Criteria.where("sizeBytes").gte(minSize).lte(maxSize));
        } else if (minSize != null && minSize > 0) {
            list.add(Criteria.where("sizeBytes").gte(minSize));
        } else if (maxSize != null && maxSize > 0) {
            list.add(Criteria.where("sizeBytes").lte(maxSize));
        }
    }

    private FolderTarget parseFolderTarget(String folder, String eventId) {
        String raw = folder != null ? folder.trim() : "ALL";
        if (raw.regionMatches(true, 0, "EVENT:", 0, 6)) {
            String parsedId = raw.substring(6).trim();
            if (!parsedId.isEmpty()) {
                return new FolderTarget("EVENT_SPECIFIC", parsedId);
            }
        }
        String upper = raw.toUpperCase(Locale.ROOT);
        if ("EVENTS".equals(upper) && eventId != null && !eventId.isBlank()) {
            return new FolderTarget("EVENT_SPECIFIC", eventId.trim());
        }
        return new FolderTarget(upper, null);
    }

    private Document buildActivityExpansionStage(Date start, Date end) {
        Document effectiveUploadTime = new Document("$ifNull", List.of("$startAt", "$createdAt"));
        Document inUploadWindow = new Document("$and", List.of(
                new Document("$gte", List.of(effectiveUploadTime, start)),
                new Document("$lte", List.of(effectiveUploadTime, end))
        ));
        Document inDeleteWindow = new Document("$and", List.of(
                isFieldPresentExpr("$endAt"),
                new Document("$gte", List.of("$endAt", start)),
                new Document("$lte", List.of("$endAt", end))
        ));

        Document categoryExpr = new Document("$switch", new Document()
                .append("branches", List.of(
                        new Document("case", new Document("$or", List.of(
                                new Document("$in", List.of("$domain", List.of("EVENTS", "EVENT_COVER"))),
                                new Document("$in", List.of("$classificationTag", List.of("EVENT_MEDIA", "EVENT_COVER")))
                        ))).append("then", "EVENTS"),
                        new Document("case", new Document("$or", List.of(
                                new Document("$in", List.of("$domain", List.of("PROFILE_PICTURE", "PROFILE_AVATAR"))),
                                new Document("$eq", List.of("$classificationTag", "PROFILE_PICTURE"))
                        ))).append("then", "PROFILE_PICTURES")
                ))
                .append("default", "GALLERY"));

        Document sizeOrZero = new Document("$ifNull", List.of("$sizeBytes", 0L));
        Document isCoverCondition = new Document("$or", List.of(
                new Document("$eq", List.of("$classificationTag", "EVENT_COVER")),
                new Document("$eq", List.of("$domain", "EVENT_COVER"))
        ));

        Document uploadEvent = new Document()
                .append("id", new Document("$concat", List.of(new Document("$toString", "$_id"), "_upload")))
                .append("domainRefId", "$domainRefId")
                .append("action", new Document("$cond", List.of(
                        isCoverCondition,
                        "COVER_UPLOADED",
                        "UPLOAD")))
                .append("fileName", new Document("$ifNull", List.of("$fileName", "file")))
                .append("mediaType", new Document("$ifNull", List.of("$mediaType", "IMAGE")))
                .append("domain", "$domain")
                .append("classificationTag", "$classificationTag")
                .append("category", categoryExpr)
                .append("entityRefId", "$entityRefId")
                .append("entityName", "$entityName")
                .append("actorUserId", "$uploaderUserId")
                .append("actorName", "$uploaderName")
                .append("role", new Document("$ifNull", List.of("$uploaderRole", "OWNER")))
                .append("sizeDeltaBytes", sizeOrZero)
                .append("timestamp", effectiveUploadTime)
                .append("permanentlyDeletedAt", "$permanentlyDeletedAt");

        Document deleteEvent = new Document()
                .append("id", new Document("$concat", List.of(new Document("$toString", "$_id"), "_delete")))
                .append("domainRefId", "$domainRefId")
                .append("action", new Document("$cond", List.of(
                        isFieldPresentExpr("$permanentlyDeletedAt"),
                        "PERMANENT_DELETE",
                        "DELETE")))
                .append("fileName", new Document("$ifNull", List.of("$fileName", "file")))
                .append("mediaType", new Document("$ifNull", List.of("$mediaType", "IMAGE")))
                .append("domain", "$domain")
                .append("classificationTag", "$classificationTag")
                .append("category", categoryExpr)
                .append("entityRefId", "$entityRefId")
                .append("entityName", "$entityName")
                .append("actorUserId", new Document("$ifNull", List.of("$deletedByUserId", "$uploaderUserId")))
                .append("actorName", new Document("$ifNull", List.of("$deletedByName", "$uploaderName")))
                .append("role", new Document("$ifNull", List.of("$uploaderRole", "OWNER")))
                .append("sizeDeltaBytes", new Document("$multiply", List.of(-1, sizeOrZero)))
                .append("timestamp", "$endAt")
                .append("permanentlyDeletedAt", "$permanentlyDeletedAt");

        return new Document("$project", new Document("events", new Document("$concatArrays", List.of(
                new Document("$cond", List.of(inUploadWindow, List.of(uploadEvent), List.of())),
                new Document("$cond", List.of(inDeleteWindow, List.of(deleteEvent), List.of()))
        ))));
    }

    /**
     * Checks that a BSON field is both present and non-null using explicit BsonNull
     * (List.of rejects Java null, and raw $ne against null treats missing fields as non-null).
     */
    private static Document isFieldPresentExpr(String fieldPath) {
        Document normalized = new Document("$ifNull", List.of(fieldPath, BsonNull.VALUE));
        return new Document("$ne", List.of(normalized, BsonNull.VALUE));
    }

    private List<Criteria> buildActivityPostFilters(String pill, String search) {
        List<Criteria> filters = new ArrayList<>();
        String normalizedPill = pill != null ? pill.trim().toUpperCase(Locale.ROOT) : "ALL";
        switch (normalizedPill) {
            case "UPLOADS" -> filters.add(Criteria.where("action").regex("UPLOAD"));
            case "DELETIONS" -> filters.add(Criteria.where("action").regex("DELETE"));
            case "GALLERY" -> filters.add(Criteria.where("category").is("GALLERY"));
            case "EVENTS" -> filters.add(Criteria.where("category").is("EVENTS"));
            case "EVENT_COVERS", "EVENT_COVER", "COVERS" -> filters.add(new Criteria().orOperator(
                    Criteria.where("classificationTag").is("EVENT_COVER"),
                    Criteria.where("domain").is("EVENT_COVER"),
                    Criteria.where("action").is("COVER_UPLOADED")
            ));
            case "PROFILE_PICTURES", "PROFILE_PICTURE", "PROFILE_AVATAR" ->
                    filters.add(Criteria.where("category").is("PROFILE_PICTURES"));
            default -> {
                // ALL pills included
            }
        }

        if (search != null && !search.isBlank()) {
            String safePattern = Pattern.quote(search.trim());
            filters.add(new Criteria().orOperator(
                    Criteria.where("fileName").regex(safePattern, "i"),
                    Criteria.where("entityName").regex(safePattern, "i"),
                    Criteria.where("actorName").regex(safePattern, "i")
            ));
        }
        return filters;
    }

    private long extractFacetCount(List<Document> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return 0L;
        }
        Number total = metadata.get(0).get("total", Number.class);
        return total != null ? total.longValue() : 0L;
    }

    private MediaActivityEntryProjection toActivityProjection(Document doc) {
        Date ts = doc.getDate("timestamp");
        Date purgedAt = doc.getDate("permanentlyDeletedAt");
        Number delta = doc.get("sizeDeltaBytes", Number.class);
        String domainStr = doc.getString("domain");
        String tagStr = doc.getString("classificationTag");
        String mediaTypeStr = doc.getString("mediaType");
        String roleStr = doc.getString("role");

        return new MediaActivityEntryProjection(
                doc.getString("id"),
                doc.getString("domainRefId"),
                doc.getString("action"),
                doc.getString("fileName"),
                parseEnumOrDefault(MediaType.class, mediaTypeStr, MediaType.IMAGE),
                domainStr != null ? MediaDomain.fromString(domainStr) : MediaDomain.GALLERY,
                parseEnumOrNull(ClassificationTag.class, tagStr),
                doc.getString("category"),
                doc.getString("entityRefId"),
                doc.getString("entityName"),
                doc.getString("actorUserId"),
                doc.getString("actorName"),
                parseEnumOrDefault(UploaderRole.class, roleStr, UploaderRole.OWNER),
                delta != null ? delta.longValue() : 0L,
                ts != null ? ts.toInstant() : Instant.now(),
                purgedAt != null ? purgedAt.toInstant() : null
        );
    }

    private <E extends Enum<E>> E parseEnumOrNull(Class<E> enumType, String value) {
        return parseEnumOrDefault(enumType, value, null);
    }

    private <E extends Enum<E>> E parseEnumOrDefault(Class<E> enumType, String value, E fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        try {
            return Enum.valueOf(enumType, value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            return fallback;
        }
    }

    private record FolderTarget(String type, String eventId) {}
}
