package com.example.Event.config;

import com.example.Event.infrastructure.persistence.document.EventAccessRequestDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.PartialIndexFilter;
import org.springframework.data.mongodb.core.query.Criteria;

/**
 * Ensures required MongoDB uniqueness invariants and query-supporting compound indexes at startup.
 * Fails fast if any required index cannot be ensured so no instance runs unprotected or unindexed.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class EventMongoIndexConfig implements ApplicationRunner {

    public static final String UNIQ_ACTIVE_EVENT_SOURCE_MEDIA_INDEX = "uniq_active_event_source_media";
    public static final String UNIQ_EVENT_ACCESS_REQUEST_PAIR_INDEX = "uniq_event_access_request_pair";
    public static final String IDX_ACCESS_REQ_EVENT_STATUS_REQUESTED = "idx_access_req_event_status_requested";
    public static final String IDX_ACCESS_REQ_STATUS_REQUESTED = "idx_access_req_status_requested";
    public static final String IDX_MEDIA_APPROVAL_STATUS_DELETED_CREATED = "idx_media_approval_status_deleted_created";
    public static final String IDX_MEDIA_APPROVAL_STATUS_REVIEWED = "idx_media_approval_status_reviewed";
    private static final int BSON_STRING_TYPE = 2;

    private final MongoTemplate mongoTemplate;

    @Override
    public void run(ApplicationArguments args) {
        Index uniqueActiveShareIndex = new Index()
                .named(UNIQ_ACTIVE_EVENT_SOURCE_MEDIA_INDEX)
                .on("eventId", Sort.Direction.ASC)
                .on("sourceMediaId", Sort.Direction.ASC)
                .unique()
                .partial(PartialIndexFilter.of(
                        Criteria.where("sourceMediaId").type(BSON_STRING_TYPE)
                                .and("deletedAt").is(null)));
        ensureIndex(EventMediaApprovalDocument.class, uniqueActiveShareIndex, UNIQ_ACTIVE_EVENT_SOURCE_MEDIA_INDEX);

        Index uniqueAccessRequestPairIndex = new Index()
                .named(UNIQ_EVENT_ACCESS_REQUEST_PAIR_INDEX)
                .on("eventId", Sort.Direction.ASC)
                .on("requesterUserId", Sort.Direction.ASC)
                .unique();
        ensureIndex(EventAccessRequestDocument.class, uniqueAccessRequestPairIndex, UNIQ_EVENT_ACCESS_REQUEST_PAIR_INDEX);

        // ESR index for per-event access-request status tab paging and exact status counts.
        Index accessEventStatusRequestedIndex = new Index()
                .named(IDX_ACCESS_REQ_EVENT_STATUS_REQUESTED)
                .on("eventId", Sort.Direction.ASC)
                .on("status", Sort.Direction.ASC)
                .on("requestedAt", Sort.Direction.DESC)
                .on("_id", Sort.Direction.ASC);
        ensureIndex(EventAccessRequestDocument.class, accessEventStatusRequestedIndex, IDX_ACCESS_REQ_EVENT_STATUS_REQUESTED);

        // ESR index for cross-event Requests Hub access-request streams and summaries.
        Index accessStatusRequestedIndex = new Index()
                .named(IDX_ACCESS_REQ_STATUS_REQUESTED)
                .on("status", Sort.Direction.ASC)
                .on("requestedAt", Sort.Direction.DESC)
                .on("_id", Sort.Direction.ASC);
        ensureIndex(EventAccessRequestDocument.class, accessStatusRequestedIndex, IDX_ACCESS_REQ_STATUS_REQUESTED);

        // ESR indexes for cross-event Requests Hub pending and processed media aggregations.
        Index mediaStatusDeletedCreatedIndex = new Index()
                .named(IDX_MEDIA_APPROVAL_STATUS_DELETED_CREATED)
                .on("status", Sort.Direction.ASC)
                .on("deletedAt", Sort.Direction.ASC)
                .on("createdAt", Sort.Direction.DESC)
                .on("_id", Sort.Direction.ASC);
        ensureIndex(EventMediaApprovalDocument.class, mediaStatusDeletedCreatedIndex, IDX_MEDIA_APPROVAL_STATUS_DELETED_CREATED);

        Index mediaStatusReviewedIndex = new Index()
                .named(IDX_MEDIA_APPROVAL_STATUS_REVIEWED)
                .on("status", Sort.Direction.ASC)
                .on("reviewedAt", Sort.Direction.DESC);
        ensureIndex(EventMediaApprovalDocument.class, mediaStatusReviewedIndex, IDX_MEDIA_APPROVAL_STATUS_REVIEWED);
    }

    private void ensureIndex(Class<?> documentClass, Index index, String indexName) {
        try {
            mongoTemplate.indexOps(documentClass).createIndex(index);
        } catch (Exception ex) {
            log.error("[Event Mongo Index] CRITICAL: Failed ensuring required index {}: {}",
                    indexName, ex.getMessage(), ex);
            throw new IllegalStateException(
                    "Required MongoDB index " + indexName + " could not be ensured", ex);
        }
    }
}
