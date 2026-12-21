package com.example.Event.infrastructure.persistence.repository;

import com.example.Event.infrastructure.persistence.document.EventMediaApprovalDocument;
import com.example.Event.shared.enums.ApprovalStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface EventMediaApprovalRepository extends MongoRepository<EventMediaApprovalDocument, String> {

    // Find approval for a specific media in an event
    Optional<EventMediaApprovalDocument> findByEventIdAndMediaId(String eventId, String mediaId);

    Optional<EventMediaApprovalDocument> findByEventIdAndMediaIdAndDeletedAtIsNull(String eventId, String mediaId);

    // Find all approvals for a specific media in an event (handles duplicates)
    List<EventMediaApprovalDocument> findByEventIdAndMediaIdOrderByStatusAsc(String eventId, String mediaId);

    List<EventMediaApprovalDocument> findByEventIdAndMediaIdAndDeletedAtIsNullOrderByStatusAsc(String eventId, String mediaId);

    // Find all approvals for an event
    List<EventMediaApprovalDocument> findByEventId(String eventId);

    List<EventMediaApprovalDocument> findByEventIdAndDeletedAtIsNull(String eventId);

    Optional<EventMediaApprovalDocument> findFirstByEventIdAndSourceMediaIdAndDeletedAtIsNull(
            String eventId, String sourceMediaId);

    // Paginated find all approvals for an event
    Page<EventMediaApprovalDocument> findByEventId(String eventId, Pageable pageable);

    Page<EventMediaApprovalDocument> findByEventIdAndDeletedAtIsNull(String eventId, Pageable pageable);

    // Find all media uploads by a user in an event
    List<EventMediaApprovalDocument> findByEventIdAndUploaderUserId(String eventId, String uploaderUserId);

    // Find all PENDING approvals for an event (for moderation review)
    List<EventMediaApprovalDocument> findByEventIdAndStatus(String eventId, ApprovalStatus status);

    List<EventMediaApprovalDocument> findByEventIdAndStatusAndDeletedAtIsNull(String eventId, ApprovalStatus status);

    // Find all media that was APPROVED in an event
    List<EventMediaApprovalDocument> findByEventIdAndStatusOrderByCreatedAtDesc(String eventId, ApprovalStatus status);

    List<EventMediaApprovalDocument> findByEventIdAndStatusAndDeletedAtIsNullOrderByCreatedAtDesc(String eventId, ApprovalStatus status);

    // Paginated find all media that was APPROVED in an event
    Page<EventMediaApprovalDocument> findByEventIdAndStatusOrderByCreatedAtDesc(String eventId, ApprovalStatus status, Pageable pageable);

    Page<EventMediaApprovalDocument> findByEventIdAndStatusAndDeletedAtIsNullOrderByCreatedAtDesc(String eventId, ApprovalStatus status, Pageable pageable);

    // Paginated profile feed query across accessible event IDs in chronological order
    Page<EventMediaApprovalDocument> findByEventIdInAndStatusAndDeletedAtIsNullOrderByCreatedAtDesc(
            Collection<String> eventIds, ApprovalStatus status, Pageable pageable);

    // Count approvals by status for badge counts across all pages
    long countByEventIdAndStatus(String eventId, ApprovalStatus status);

    long countByEventIdAndStatusAndDeletedAtIsNull(String eventId, ApprovalStatus status);

    long countByEventId(String eventId);

    long countByEventIdAndDeletedAtIsNull(String eventId);

    long countByEventIdInAndStatusAndDeletedAtIsNull(Collection<String> eventIds, ApprovalStatus status);

    long countByEventIdInAndStatusInAndReviewedAtIsNotNull(
            Collection<String> eventIds, Collection<ApprovalStatus> statuses);

    List<EventMediaApprovalDocument> findByEventIdInAndStatusInAndReviewedAtIsNotNullOrderByReviewedAtDesc(
            Collection<String> eventIds, Collection<ApprovalStatus> statuses, Pageable pageable);

    record EventMediaTypeCountProjection(String eventId, String mediaType, String mimeType, long count) {}

    record MediaEventLinkProjection(String mediaId, String eventId) {}

    @Aggregation(pipeline = {
            "{ '$match': { 'mediaId': { '$in': ?0 }, 'status': ?1, 'deletedAt': null } }",
            "{ '$project': { '_id': 0, 'mediaId': 1, 'eventId': 1 } }"
    })
    List<MediaEventLinkProjection> findActiveEventLinksByMediaIds(Collection<String> mediaIds, ApprovalStatus status);

    @Aggregation(pipeline = {
            "{ '$match': { 'eventId': { '$in': ?0 }, 'status': ?1, 'deletedAt': null } }",
            "{ '$group': { '_id': { 'eventId': '$eventId', 'mediaType': '$mediaType', 'mimeType': '$mimeType' }, 'count': { '$sum': 1 } } }",
            "{ '$project': { '_id': 0, 'eventId': '$_id.eventId', 'mediaType': '$_id.mediaType', 'mimeType': '$_id.mimeType', 'count': 1 } }"
    })
    List<EventMediaTypeCountProjection> countActiveMediaBreakdownByEventIds(Collection<String> eventIds, ApprovalStatus status);

    @Aggregation(pipeline = {
            "{ '$match': { 'eventId': { '$in': ?0 }, 'status': ?1, 'deletedWithEvent': true } }",
            "{ '$group': { '_id': { 'eventId': '$eventId', 'mediaType': '$mediaType', 'mimeType': '$mimeType' }, 'count': { '$sum': 1 } } }",
            "{ '$project': { '_id': 0, 'eventId': '$_id.eventId', 'mediaType': '$_id.mediaType', 'mimeType': '$_id.mimeType', 'count': 1 } }"
    })
    List<EventMediaTypeCountProjection> countDeletedWithEventMediaBreakdownByEventIds(Collection<String> eventIds, ApprovalStatus status);

    // Delete approvals for a media (if media is deleted)
    void deleteByMediaId(String mediaId);

    void deleteAllByEventId(String eventId);

    List<EventMediaApprovalDocument> findByEventIdAndDeletedAtIsNotNull(String eventId);

    List<EventMediaApprovalDocument> findByMediaId(String mediaId);
}