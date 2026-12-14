package com.example.Gallery.application.service.impl;

import com.example.Gallery.api.dto.response.MediaItemResponse;
import com.example.Gallery.api.dto.response.TimelineGroupResponse;
import com.example.Gallery.api.dto.response.TimelineResponse;
import com.example.Gallery.application.service.interfaces.ITimelineService;
import com.example.Gallery.infrastructure.mapper.GalleryMediaMapper;
import com.example.Gallery.infrastructure.mapper.TimelineMapper;
import com.example.Gallery.infrastructure.persistence.document.GalleryMediaDocument;
import com.example.Gallery.infrastructure.persistence.repository.TimelineCountResult;
import com.example.Gallery.infrastructure.persistence.repository.TimelineGroupAggregationResult;
import com.example.Gallery.shared.enums.MediaType;
import com.example.Gallery.shared.enums.TimelineGroupType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.aggregation.Aggregation;
import org.springframework.data.mongodb.core.aggregation.AggregationOperation;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class TimelineServiceImpl implements ITimelineService {

    private static final String COLLECTION_NAME = "gallery_media";
    private static final ZoneId TIMELINE_ZONE = ZoneId.of("Asia/Kolkata");

    private final GalleryMediaMapper galleryMediaMapper;
    private final TimelineMapper timelineMapper;
    private final MongoTemplate mongoTemplate;

    @Override
    public TimelineResponse getTimeline(String userId, TimelineGroupType groupBy) {
        return getTimeline(userId, groupBy, 0, 10, null, null);
    }

    @Override
    public TimelineResponse getTimeline(String userId, TimelineGroupType groupBy, int page, int size) {
        return getTimeline(userId, groupBy, page, size, null, null);
    }

    @Override
    public TimelineResponse getTimeline(String userId, TimelineGroupType groupBy, int page, int size,
                                        MediaType type, Boolean favoritesOnly) {
        TimelineGroupType groupType = groupBy != null ? groupBy : TimelineGroupType.DAILY;
        return getGroupedTimeline(userId, groupType, page, size, type, favoritesOnly);
    }

    @Override
    public TimelineResponse getDailyTimeline(String userId) {
        return getDailyTimeline(userId, 0, 10);
    }

    @Override
    public TimelineResponse getDailyTimeline(String userId, int page, int size) {
        return getGroupedTimeline(userId, TimelineGroupType.DAILY, page, size, null, null);
    }

    @Override
    public TimelineResponse getMonthlyTimeline(String userId) {
        return getMonthlyTimeline(userId, 0, 10);
    }

    @Override
    public TimelineResponse getMonthlyTimeline(String userId, int page, int size) {
        return getGroupedTimeline(userId, TimelineGroupType.MONTHLY, page, size, null, null);
    }

    @Override
    public TimelineResponse getYearlyTimeline(String userId) {
        return getYearlyTimeline(userId, 0, 10);
    }

    @Override
    public TimelineResponse getYearlyTimeline(String userId, int page, int size) {
        return getGroupedTimeline(userId, TimelineGroupType.YEARLY, page, size, null, null);
    }

    @Override
    public Page<MediaItemResponse> getGroupItems(String userId, TimelineGroupType groupBy, String groupDate, int page, int size) {
        return getGroupItems(userId, groupBy, groupDate, page, size, null, null);
    }

    @Override
    public Page<MediaItemResponse> getGroupItems(String userId, TimelineGroupType groupBy, String groupDate,
                                                   int page, int size, MediaType type, Boolean favoritesOnly) {
        int validPage = Math.max(0, page);
        int validSize = Math.min(100, Math.max(1, size));
        Instant[] range = parseDateRange(groupBy, groupDate);
        Pageable pageable = PageRequest.of(validPage, validSize, Sort.by(Sort.Direction.DESC, "uploadedAt"));

        Criteria criteria = buildBaseCriteria(userId, type, favoritesOnly)
                .and("uploadedAt").gte(range[0]).lte(range[1]);
        Query countQuery = new Query(criteria);
        long total = mongoTemplate.count(countQuery, GalleryMediaDocument.class);
        Query itemsQuery = new Query(criteria).with(pageable);
        List<MediaItemResponse> content = mongoTemplate.find(itemsQuery, GalleryMediaDocument.class)
                .stream()
                .map(galleryMediaMapper::toMediaItemResponse)
                .toList();
        return new PageImpl<>(content, pageable, total);
    }

    private TimelineResponse getGroupedTimeline(String userId, TimelineGroupType groupType, int page, int size,
                                                MediaType type, Boolean favoritesOnly) {
        int validPage = Math.max(0, page);
        int validSize = Math.min(50, Math.max(1, size));
        long skip = (long) validPage * validSize;

        String dateFormat = switch (groupType) {
            case DAILY -> "%Y-%m-%d";
            case MONTHLY -> "%Y-%m";
            case YEARLY -> "%Y";
        };
        String timelineTypeLabel = groupType.name().toLowerCase(Locale.ENGLISH);

        Criteria matchCriteria = buildBaseCriteria(userId, type, favoritesOnly);
        AggregationOperation projectOp = ctx -> new Document("$project", new Document(
                "dateKey",
                new Document("$dateToString", new Document("format", dateFormat)
                        .append("date", "$uploadedAt")
                        .append("timezone", TIMELINE_ZONE.getId()))
        ));

        Aggregation pagedAgg = Aggregation.newAggregation(
                Aggregation.match(matchCriteria),
                projectOp,
                Aggregation.group("dateKey").count().as("count"),
                Aggregation.sort(Sort.Direction.DESC, "_id"),
                Aggregation.skip(skip),
                Aggregation.limit(validSize)
        );
        List<TimelineGroupAggregationResult> groupedData = mongoTemplate
                .aggregate(pagedAgg, COLLECTION_NAME, TimelineGroupAggregationResult.class)
                .getMappedResults();

        Aggregation countAgg = Aggregation.newAggregation(
                Aggregation.match(matchCriteria),
                projectOp,
                Aggregation.group("dateKey"),
                Aggregation.count().as("total")
        );
        TimelineCountResult countResult = mongoTemplate
                .aggregate(countAgg, COLLECTION_NAME, TimelineCountResult.class)
                .getUniqueMappedResult();
        int totalGroups = countResult != null ? (int) countResult.getTotal() : 0;
        boolean hasMore = skip + validSize < totalGroups;

        List<TimelineGroupResponse> groups = groupedData.stream()
                .map(group -> {
                    String label = groupType == TimelineGroupType.MONTHLY
                            ? formatMonthlyLabel(group.getDate())
                            : group.getDate();
                    return buildTimelineGroup(groupType, label, group.getDate(), group.getCount(), userId, type, favoritesOnly);
                })
                .toList();

        return new TimelineResponse(timelineTypeLabel, groups, totalGroups, validPage, validSize, hasMore);
    }

    private Criteria buildBaseCriteria(String userId, MediaType type, Boolean favoritesOnly) {
        Criteria criteria = Criteria.where("userId").is(userId).and("deletedAt").is(null);
        if (type != null) {
            criteria = criteria.and("type").is(type);
        }
        if (Boolean.TRUE.equals(favoritesOnly)) {
            criteria = criteria.and("isFavorite").is(true);
        }
        return criteria;
    }

    private Instant[] parseDateRange(TimelineGroupType type, String dateLabel) {
        Instant start;
        Instant end;
        try {
            switch (type) {
                case DAILY -> {
                    LocalDate date = LocalDate.parse(dateLabel);
                    start = date.atStartOfDay(TIMELINE_ZONE).toInstant();
                    end = date.plusDays(1).atStartOfDay(TIMELINE_ZONE).toInstant().minusNanos(1);
                }
                case MONTHLY -> {
                    YearMonth ym;
                    try {
                        ym = YearMonth.parse(dateLabel);
                    } catch (DateTimeParseException ex) {
                        ym = YearMonth.parse(dateLabel, DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH));
                    }
                    start = ym.atDay(1).atStartOfDay(TIMELINE_ZONE).toInstant();
                    end = ym.plusMonths(1).atDay(1).atStartOfDay(TIMELINE_ZONE).toInstant().minusNanos(1);
                }
                case YEARLY -> {
                    Year y = Year.parse(dateLabel);
                    start = y.atDay(1).atStartOfDay(TIMELINE_ZONE).toInstant();
                    end = y.plusYears(1).atDay(1).atStartOfDay(TIMELINE_ZONE).toInstant().minusNanos(1);
                }
                default -> {
                    start = Instant.EPOCH;
                    end = Instant.now();
                }
            }
        } catch (Exception e) {
            log.warn("Failed to parse date range for type {} and label {}: {}", type, dateLabel, e.getMessage());
            start = Instant.EPOCH;
            end = Instant.now();
        }
        return new Instant[]{start, end};
    }

    private String formatMonthlyLabel(String yearMonthStr) {
        if (yearMonthStr == null || yearMonthStr.isBlank()) {
            return "Unknown";
        }
        try {
            return YearMonth.parse(yearMonthStr).format(DateTimeFormatter.ofPattern("MMMM yyyy"));
        } catch (Exception e) {
            return yearMonthStr;
        }
    }

    private TimelineGroupResponse buildTimelineGroup(TimelineGroupType type, String label, String dateStr,
                                                     long totalCount, String userId,
                                                     MediaType mediaType, Boolean favoritesOnly) {
        Instant[] range = parseDateRange(type, dateStr);
        Pageable initialPageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "uploadedAt"));
        Criteria criteria = buildBaseCriteria(userId, mediaType, favoritesOnly)
                .and("uploadedAt").gte(range[0]).lte(range[1]);
        List<MediaItemResponse> items = mongoTemplate.find(new Query(criteria).with(initialPageable), GalleryMediaDocument.class)
                .stream()
                .map(galleryMediaMapper::toMediaItemResponse)
                .toList();

        boolean hasMore = totalCount > items.size();
        return timelineMapper.toTimelineGroupResponse(
                type, label, dateStr, items, 0, items.size(), totalCount, hasMore);
    }
}
