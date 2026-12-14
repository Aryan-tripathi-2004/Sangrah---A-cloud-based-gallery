package com.example.Event.application.service.impl;

import com.example.Event.application.service.helper.EventAccountMediaPurger;
import com.example.Event.application.service.helper.EventDeletionTransactionHelper;
import com.example.Event.application.service.interfaces.IEventAccountPurgeService;
import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.infrastructure.persistence.repository.EventAccessRequestRepository;
import com.example.Event.infrastructure.persistence.repository.EventActivityLogRepository;
import com.example.Event.infrastructure.persistence.repository.EventMediaApprovalRepository;
import com.example.Event.infrastructure.persistence.repository.EventRepository;
import com.example.Event.shared.enums.EventStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.bson.Document;
import org.bson.types.ObjectId;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Coordinates permanent user account cleanup across owned events using bounded keyset batches,
 * delegated bulk remote media purging, transactional per-event cascade deletion, and atomic
 * MongoDB collaborator $pull updates. Retains failed references so Auth retries until cleared.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EventAccountPurgeServiceImpl implements IEventAccountPurgeService {

    private static final int DEFAULT_EVENT_BATCH_SIZE = 50;
    private static final int DEFAULT_APPROVAL_BATCH_SIZE = 100;

    private final EventRepository eventRepository;
    private final EventMediaApprovalRepository approvalRepository;
    private final EventAccessRequestRepository accessRequestRepository;
    private final EventActivityLogRepository activityLogRepository;
    private final EventAccountMediaPurger accountMediaPurger;
    private final EventDeletionTransactionHelper deletionTransactionHelper;
    private final MongoTemplate mongoTemplate;

    @Value("${event.account-purge.event-batch-size:50}")
    private int eventBatchSize = DEFAULT_EVENT_BATCH_SIZE;

    @Value("${event.account-purge.approval-batch-size:100}")
    private int approvalBatchSize = DEFAULT_APPROVAL_BATCH_SIZE;

    @Override
    public void purgeAllUserEventData(String userId) {
        if (userId == null || userId.isBlank()) {
            return;
        }

        int safeEventBatch = Math.max(1, eventBatchSize);
        int safeApprovalBatch = Math.max(1, approvalBatchSize);
        int totalEventsSeen = 0;
        int failedAssetCount = 0;
        Exception lastFailure = null;
        String lastEventId = null;

        while (true) {
            List<EventDocument> eventBatch = fetchNextOwnedEventBatch(userId, lastEventId, safeEventBatch);
            if (eventBatch.isEmpty()) {
                break;
            }
            for (EventDocument event : eventBatch) {
                lastEventId = event.getId();
                totalEventsSeen++;
                EventCleanupOutcome outcome = cleanupEventAssets(event, userId, safeApprovalBatch);
                failedAssetCount += outcome.failedCount();
                if (outcome.lastFailure() != null) {
                    lastFailure = outcome.lastFailure();
                }
            }
            if (eventBatch.size() < safeEventBatch) {
                break;
            }
        }

        Query collabQuery = Query.query(Criteria.where("collaborators.userId").is(userId));
        Update pullCollab = new Update().pull("collaborators", new Document("userId", userId));
        mongoTemplate.updateMulti(collabQuery, pullCollab, EventDocument.class);

        accessRequestRepository.deleteAllByRequesterUserId(userId);
        activityLogRepository.deleteAllByOwnerUserId(userId);

        if (failedAssetCount > 0) {
            throw new IllegalStateException(
                    "Event account purge incomplete for user " + userId + ": failedAssetCount=" + failedAssetCount,
                    lastFailure);
        }

        log.info("[Account Purge] Permanently purged {} event(s) and references for user {}",
                totalEventsSeen, userId);
    }

    private EventCleanupOutcome cleanupEventAssets(EventDocument event, String userId, int safeApprovalBatch) {
        String eventId = event.getId();
        boolean coverFailed = false;
        int failedForEvent = 0;
        Exception lastFailure = null;

        String coverId = event.getCoverImageId();
        if (coverId != null && !coverId.isBlank()) {
            EventAccountMediaPurger.BulkPurgeResult coverResult =
                    accountMediaPurger.permanentlyDeleteBatch(List.of(coverId), userId);
            if (coverResult.clearedIds().contains(coverId)) {
                event.setCoverImageId(null);
            } else {
                coverFailed = true;
                failedForEvent++;
                lastFailure = coverResult.lastFailure();
            }
        }

        String lastApprovalId = null;
        while (true) {
            List<EventMediaApprovalDocument> approvalBatch =
                    fetchNextApprovalBatch(eventId, lastApprovalId, safeApprovalBatch);
            if (approvalBatch.isEmpty()) {
                break;
            }

            List<String> mediaIds = new ArrayList<>();
            for (EventMediaApprovalDocument approval : approvalBatch) {
                lastApprovalId = approval.getId();
                if (approval.getMediaId() != null && !approval.getMediaId().isBlank()) {
                    mediaIds.add(approval.getMediaId());
                }
            }

            EventAccountMediaPurger.BulkPurgeResult mediaResult =
                    accountMediaPurger.permanentlyDeleteBatch(mediaIds, userId);
            if (mediaResult.lastFailure() != null) {
                lastFailure = mediaResult.lastFailure();
            }

            List<EventMediaApprovalDocument> clearedApprovals = new ArrayList<>();
            for (EventMediaApprovalDocument approval : approvalBatch) {
                String mediaId = approval.getMediaId();
                if (mediaId == null || mediaId.isBlank() || mediaResult.clearedIds().contains(mediaId)) {
                    clearedApprovals.add(approval);
                } else {
                    failedForEvent++;
                }
            }

            if (!clearedApprovals.isEmpty()) {
                approvalRepository.deleteAll(clearedApprovals);
            }
            if (approvalBatch.size() < safeApprovalBatch) {
                break;
            }
        }

        if (!coverFailed && failedForEvent == 0) {
            deletionTransactionHelper.deleteEventCascadeRecords(eventId, List.of());
        } else {
            event.setStatus(EventStatus.DELETED);
            if (event.getDeletedAt() == null) {
                event.setDeletedAt(Instant.now());
            }
            event.setUpdatedAt(Instant.now());
            eventRepository.save(event);
        }

        return new EventCleanupOutcome(failedForEvent, lastFailure);
    }

    private List<EventDocument> fetchNextOwnedEventBatch(String userId, String lastEventId, int limit) {
        Criteria criteria = Criteria.where("ownerUserId").is(userId);
        if (lastEventId != null) {
            criteria = new Criteria().andOperator(criteria, buildIdCursorCriteria(lastEventId));
        }
        Query query = Query.query(criteria)
                .with(Sort.by(Sort.Order.asc("_id")))
                .limit(limit);
        return mongoTemplate.find(query, EventDocument.class);
    }

    private List<EventMediaApprovalDocument> fetchNextApprovalBatch(String eventId, String lastApprovalId, int limit) {
        Criteria criteria = Criteria.where("eventId").is(eventId);
        if (lastApprovalId != null) {
            criteria = new Criteria().andOperator(criteria, buildIdCursorCriteria(lastApprovalId));
        }
        Query query = Query.query(criteria)
                .with(Sort.by(Sort.Order.asc("_id")))
                .limit(limit);
        return mongoTemplate.find(query, EventMediaApprovalDocument.class);
    }

    private Criteria buildIdCursorCriteria(String lastId) {
        return ObjectId.isValid(lastId)
                ? Criteria.where("_id").gt(new ObjectId(lastId))
                : Criteria.where("_id").gt(lastId);
    }

    private record EventCleanupOutcome(int failedCount, Exception lastFailure) {}
}
