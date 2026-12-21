package com.example.Media.infrastructure.persistence.repository;

import com.example.Media.api.dto.response.CategorySummaryProjection;
import com.example.Media.api.dto.response.MediaTypeSummaryProjection;
import com.example.Media.infrastructure.persistence.document.StorageUsageLedgerDocument;
import com.example.Media.shared.enums.MediaDomain;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface StorageUsageLedgerRepository extends MongoRepository<StorageUsageLedgerDocument, String>, StorageUsageLedgerRepositoryCustom {

    String MATCH_OVERLAP_PIPELINE =
            "{ '$match': { 'userId': ?0, 'startAt': { '$lte': ?2 }, '$or': [ { 'endAt': null }, { 'endAt': { '$gte': ?1 } } ] } }";
    String MATCH_UPLOADED_IN_PERIOD_PIPELINE =
            "{ '$match': { 'userId': ?0, '$or': [ { 'startAt': { '$gte': ?1, '$lte': ?2 } }, { 'startAt': null, 'createdAt': { '$gte': ?1, '$lte': ?2 } } ] } }";

    String CATEGORY_STAGE_1 = "{ '$project': { " +
            "'category': { '$switch': { 'branches': [ " +
                "{ 'case': { '$or': [ { '$in': [ '$domain', ['EVENTS', 'EVENT_COVER'] ] }, { '$in': [ '$classificationTag', ['EVENT_MEDIA', 'EVENT_COVER'] ] } ] }, 'then': 'EVENTS' }, " +
                "{ 'case': { '$or': [ { '$in': [ '$domain', ['PROFILE_PICTURE', 'PROFILE_AVATAR'] ] }, { '$eq': [ '$classificationTag', 'PROFILE_PICTURE' ] } ] }, 'then': 'PROFILE_PICTURES' } " +
            "], 'default': 'GALLERY' } }, " +
            "'sizeBytes': { '$ifNull': [ '$sizeBytes', 0 ] }, " +
            "'isCover': { '$or': [ { '$eq': [ '$domain', 'EVENT_COVER' ] }, { '$eq': [ '$classificationTag', 'EVENT_COVER' ] } ] }, " +
            "'coverCount': { '$cond': [ { '$or': [ { '$eq': [ '$domain', 'EVENT_COVER' ] }, { '$eq': [ '$classificationTag', 'EVENT_COVER' ] } ] }, 1, 0 ] }, " +
            "'coverBytes': { '$cond': [ { '$or': [ { '$eq': [ '$domain', 'EVENT_COVER' ] }, { '$eq': [ '$classificationTag', 'EVENT_COVER' ] } ] }, { '$ifNull': [ '$sizeBytes', 0 ] }, 0 ] }, " +
            "'effectiveStart': { '$max': [ { '$ifNull': [ '$startAt', '$createdAt' ] }, ?1 ] }, " +
            "'effectiveEnd': { '$min': [ { '$ifNull': [ '$endAt', ?3 ] }, ?2, ?3 ] } " +
    "} }";
    String CATEGORY_STAGE_2 = "{ '$project': { " +
            "'category': 1, 'sizeBytes': 1, 'isCover': 1, 'coverCount': 1, 'coverBytes': 1, " +
            "'byteDays': { '$cond': [ { '$gt': [ '$effectiveStart', '$effectiveEnd' ] }, 0, " +
                "{ '$multiply': [ '$sizeBytes', { '$add': [ { '$floor': { '$divide': [ { '$subtract': [ '$effectiveEnd', '$effectiveStart' ] }, 86400000 ] } }, 1 ] } ] } ] } " +
    "} }";
    String CATEGORY_STAGE_3 = "{ '$project': { " +
            "'category': 1, 'sizeBytes': 1, 'coverCount': 1, 'coverBytes': 1, 'byteDays': 1, " +
            "'coverByteDays': { '$cond': [ '$isCover', '$byteDays', 0 ] } " +
    "} }";
    String CATEGORY_STAGE_4 = "{ '$group': { " +
            "'_id': '$category', " +
            "'totalBytes': { '$sum': '$sizeBytes' }, " +
            "'fileCount': { '$sum': 1 }, " +
            "'coversBytes': { '$sum': '$coverBytes' }, " +
            "'coversCount': { '$sum': '$coverCount' }, " +
            "'totalByteDays': { '$sum': '$byteDays' }, " +
            "'coversByteDays': { '$sum': '$coverByteDays' } " +
    "} }";
    String CATEGORY_STAGE_5 = "{ '$project': { '_id': 0, 'category': '$_id', 'totalBytes': 1, 'fileCount': 1, 'coversBytes': 1, 'coversCount': 1, 'totalByteDays': 1, 'coversByteDays': 1 } }";

    String MEDIA_TYPE_STAGE_1 = "{ '$project': { " +
            "'normalizedType': { '$cond': [ { '$eq': [ '$mediaType', 'VIDEO' ] }, 'VIDEO', 'IMAGE' ] }, " +
            "'sizeBytes': { '$ifNull': [ '$sizeBytes', 0 ] }, " +
            "'effectiveStart': { '$max': [ { '$ifNull': [ '$startAt', '$createdAt' ] }, ?1 ] }, " +
            "'effectiveEnd': { '$min': [ { '$ifNull': [ '$endAt', ?3 ] }, ?2, ?3 ] } " +
    "} }";
    String MEDIA_TYPE_STAGE_2 = "{ '$project': { " +
            "'normalizedType': 1, 'sizeBytes': 1, " +
            "'byteDays': { '$cond': [ { '$gt': [ '$effectiveStart', '$effectiveEnd' ] }, 0, " +
                "{ '$multiply': [ '$sizeBytes', { '$add': [ { '$floor': { '$divide': [ { '$subtract': [ '$effectiveEnd', '$effectiveStart' ] }, 86400000 ] } }, 1 ] } ] } ] } " +
    "} }";
    String MEDIA_TYPE_STAGE_3 = "{ '$group': { " +
            "'_id': '$normalizedType', " +
            "'totalBytes': { '$sum': '$sizeBytes' }, " +
            "'fileCount': { '$sum': 1 }, " +
            "'totalByteDays': { '$sum': '$byteDays' } " +
    "} }";
    String MEDIA_TYPE_STAGE_4 = "{ '$project': { '_id': 0, 'mediaType': '$_id', 'totalBytes': 1, 'fileCount': 1, 'totalByteDays': 1 } }";

    @Aggregation(pipeline = { MATCH_OVERLAP_PIPELINE, CATEGORY_STAGE_1, CATEGORY_STAGE_2, CATEGORY_STAGE_3, CATEGORY_STAGE_4, CATEGORY_STAGE_5 })
    List<CategorySummaryProjection> aggregateCategorySummary(String userId, Instant startDate, Instant endDate, Instant now);

    @Aggregation(pipeline = { MATCH_UPLOADED_IN_PERIOD_PIPELINE, CATEGORY_STAGE_1, CATEGORY_STAGE_2, CATEGORY_STAGE_3, CATEGORY_STAGE_4, CATEGORY_STAGE_5 })
    List<CategorySummaryProjection> aggregateCategorySummaryUploadedInPeriod(String userId, Instant startDate, Instant endDate, Instant now);

    @Aggregation(pipeline = { MATCH_OVERLAP_PIPELINE, MEDIA_TYPE_STAGE_1, MEDIA_TYPE_STAGE_2, MEDIA_TYPE_STAGE_3, MEDIA_TYPE_STAGE_4 })
    List<MediaTypeSummaryProjection> aggregateMediaTypeSummary(String userId, Instant startDate, Instant endDate, Instant now);

    @Aggregation(pipeline = { MATCH_UPLOADED_IN_PERIOD_PIPELINE, MEDIA_TYPE_STAGE_1, MEDIA_TYPE_STAGE_2, MEDIA_TYPE_STAGE_3, MEDIA_TYPE_STAGE_4 })
    List<MediaTypeSummaryProjection> aggregateMediaTypeSummaryUploadedInPeriod(String userId, Instant startDate, Instant endDate, Instant now);

    @Aggregation(pipeline = {
            "{ '$match': { 'userId': ?0, 'endAt': null } }",
            "{ '$group': { '_id': null, 'totalBytes': { '$sum': { '$ifNull': [ '$sizeBytes', 0 ] } } } }"
    })
    Long sumActiveSizeBytesByUserId(String userId);

    // Overlapping period queries for accurate prorated billing (files active at any point in [startDate, endDate])
    @Query("{ 'startAt': { $lte: ?1 }, $or: [ { 'endAt': null }, { 'endAt': { $gte: ?0 } } ] }")
    Page<StorageUsageLedgerDocument> findActiveLedgerInPeriod(Instant startDate, Instant endDate, Pageable pageable);

    @Query("{ 'userId': ?0, 'startAt': { $lte: ?2 }, $or: [ { 'endAt': null }, { 'endAt': { $gte: ?1 } } ] }")
    Page<StorageUsageLedgerDocument> findActiveLedgerInPeriodForUser(String userId, Instant startDate, Instant endDate, Pageable pageable);

    @Query("{ 'userId': ?0, 'startAt': { $lte: ?2 }, $or: [ { 'endAt': null }, { 'endAt': { $gte: ?1 } } ] }")
    List<StorageUsageLedgerDocument> findActiveLedgerInPeriodForUser(String userId, Instant startDate, Instant endDate);

    // Strict period ledger query for Billing Dashboard views (items uploaded OR deleted within [startDate, endDate])
    @Query("{ 'userId': ?0, $or: [ { 'startAt': { $gte: ?1, $lte: ?2 } }, { 'startAt': null, 'createdAt': { $gte: ?1, $lte: ?2 } }, { 'endAt': { $gte: ?1, $lte: ?2 } } ] }")
    Page<StorageUsageLedgerDocument> findPeriodActivityLedgerForUser(String userId, Instant startDate, Instant endDate, Pageable pageable);

    // Find ledger entries for a user in a date range (for billing)
    List<StorageUsageLedgerDocument> findByUserIdAndStartAtBetween(String userId, Instant startDate, Instant endDate);

    // Find paginated ledger entries across all users in a date range (for batch billing)
    Page<StorageUsageLedgerDocument> findByStartAtBetween(Instant startDate, Instant endDate, Pageable pageable);

    // Find ledger entries for a user and domain in a date range
    List<StorageUsageLedgerDocument> findByUserIdAndDomainAndStartAtBetween(String userId, MediaDomain domain, Instant startDate, Instant endDate);

    // Find all active ledger entries for a user
    List<StorageUsageLedgerDocument> findByUserIdAndEndAtIsNull(String userId);

    // Find ledger entry by domain reference
    List<StorageUsageLedgerDocument> findByDomainRefId(String domainRefId);

    // Find ledger entries by multiple domain references
    List<StorageUsageLedgerDocument> findByDomainRefIdIn(List<String> domainRefIds);

    // Find all entries for a user across all domains
    List<StorageUsageLedgerDocument> findByUserId(String userId);

    // Find entries by domain
    List<StorageUsageLedgerDocument> findByDomain(MediaDomain domain);

    Optional<StorageUsageLedgerDocument> findFirstByDomainRefId(String domainRefId);

    Optional<StorageUsageLedgerDocument> findFirstByDomainRefIdAndUserId(String domainRefId, String userId);

    List<StorageUsageLedgerDocument> findByUserIdAndPermanentlyDeletedAtIsNull(String userId);

    void deleteAllByUserId(String userId);
}
