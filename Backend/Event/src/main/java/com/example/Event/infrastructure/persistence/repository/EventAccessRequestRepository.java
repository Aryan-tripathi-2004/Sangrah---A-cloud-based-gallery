package com.example.Event.infrastructure.persistence.repository;

import com.example.Event.infrastructure.persistence.document.EventAccessRequestDocument;
import com.example.Event.shared.enums.ApprovalStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * Repository for EventAccessRequest persistence in MongoDB.
 */
@Repository
public interface EventAccessRequestRepository extends MongoRepository<EventAccessRequestDocument, String> {
    /**
     * Find access requests by event ID
     */
    List<EventAccessRequestDocument> findByEventId(String eventId);

    /**
     * Find access request by event and requester user
     */
    Optional<EventAccessRequestDocument> findByEventIdAndRequesterUserId(String eventId, String requesterUserId);

    /**
     * Find pending requests for an event
     */
    List<EventAccessRequestDocument> findByEventIdAndStatus(String eventId, ApprovalStatus status);

    Page<EventAccessRequestDocument> findByEventIdAndStatus(String eventId, ApprovalStatus status, Pageable pageable);

    long countByEventIdAndStatus(String eventId, ApprovalStatus status);

    /**
     * Find requests for an event by status (ordered by timestamp)
     */
    List<EventAccessRequestDocument> findByEventIdAndStatusInOrderByRequestedAtDesc(String eventId, List<ApprovalStatus> status);

    Page<EventAccessRequestDocument> findByEventIdAndStatusInOrderByRequestedAtDesc(String eventId, List<ApprovalStatus> status, Pageable pageable);

    Page<EventAccessRequestDocument> findByEventIdAndStatusIn(String eventId, Collection<ApprovalStatus> statuses, Pageable pageable);

    /**
     * Find all requests by status across all events
     */
    List<EventAccessRequestDocument> findByStatus(ApprovalStatus status);

    /**
     * Check for duplicate pending request from same requester
     */
    Optional<EventAccessRequestDocument> findByEventIdAndRequesterUserIdAndStatus(
            String eventId,
            String requesterUserId,
            ApprovalStatus status);

    /**
     * Find access requests by requester user ID
     */
    List<EventAccessRequestDocument> findByRequesterUserId(String requesterUserId);

    List<EventAccessRequestDocument> findByRequesterUserIdAndEventIdIn(
            String requesterUserId, Collection<String> eventIds);

    /**
     * Find access requests across multiple events by status
     */
    List<EventAccessRequestDocument> findByEventIdInAndStatus(List<String> eventIds, ApprovalStatus status);

    List<EventAccessRequestDocument> findByEventIdInAndStatusInOrderByRequestedAtDesc(List<String> eventIds, List<ApprovalStatus> statuses);

    long countByEventIdInAndStatus(List<String> eventIds, ApprovalStatus status);

    long countByEventIdInAndStatusIn(Collection<String> eventIds, Collection<ApprovalStatus> statuses);

    List<EventAccessRequestDocument> findByEventIdInAndStatusOrderByRequestedAtDesc(
            Collection<String> eventIds, ApprovalStatus status, Pageable pageable);

    List<EventAccessRequestDocument> findByEventIdInAndStatusInOrderByRequestedAtDesc(
            Collection<String> eventIds, Collection<ApprovalStatus> statuses, Pageable pageable);

    void deleteAllByEventId(String eventId);

    void deleteAllByRequesterUserId(String requesterUserId);
}
