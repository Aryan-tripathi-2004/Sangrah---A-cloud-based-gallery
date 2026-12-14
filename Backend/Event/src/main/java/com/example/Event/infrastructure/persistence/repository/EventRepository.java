package com.example.Event.infrastructure.persistence.repository;

import com.example.Event.infrastructure.persistence.document.EventDocument;
import com.example.Event.shared.enums.EventStatus;
import com.example.Event.shared.enums.EventVisibility;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;

@Repository
public interface EventRepository extends MongoRepository<EventDocument, String> {
    List<EventDocument> findByOwnerUserId(String ownerUserId);

    Page<EventDocument> findByOwnerUserId(String ownerUserId, Pageable pageable);

    List<EventDocument> findByVisibility(EventVisibility visibility);

    Page<EventDocument> findByVisibility(EventVisibility visibility, Pageable pageable);

    List<EventDocument> findByVisibilityIn(List<EventVisibility> visibilities);

    Page<EventDocument> findByVisibilityIn(List<EventVisibility> visibilities, Pageable pageable);

    @Query("{ $and: [ { 'status': { $ne: 'DELETED' } }, { 'deletedAt': null }, { $or: [ { 'visibility': { $in: ['PUBLIC', 'PROTECTED'] } }, { 'ownerUserId': ?0 } ] } ] }")
    Page<EventDocument> findGlobalVisibleEvents(String ownerUserId, Pageable pageable);

    @Query("{ $and: [ { 'status': { $ne: 'DELETED' } }, { 'deletedAt': null }, { $or: [ { 'visibility': { $in: ['PUBLIC', 'PROTECTED'] } }, { 'ownerUserId': ?0 } ] } ] }")
    List<EventDocument> findGlobalVisibleEvents(String ownerUserId);

    Page<EventDocument> findByOwnerUserIdAndVisibility(String ownerUserId, EventVisibility visibility, Pageable pageable);

    List<EventDocument> findByOwnerUserIdAndVisibility(String ownerUserId, EventVisibility visibility);

    Page<EventDocument> findByOwnerUserIdAndIdIn(String ownerUserId, List<String> eventIds, Pageable pageable);

    List<EventDocument> findByStatusAndScheduledPurgeAtLessThanEqual(EventStatus status, Instant deadline);

    Page<EventDocument> findByStatusAndScheduledPurgeAtLessThanEqual(
            EventStatus status, Instant deadline, Pageable pageable);

    List<EventDocument> findByOwnerUserIdAndStatus(String ownerUserId, EventStatus status);

    Page<EventDocument> findByOwnerUserIdAndDeletedAtIsNotNull(String ownerUserId, Pageable pageable);

    List<EventDocument> findByOwnerUserIdAndDeletedAtIsNull(String ownerUserId);

    Page<EventDocument> findByOwnerUserIdAndDeletedAtIsNullAndStatusNotAndVisibilityIn(
            String ownerUserId,
            EventStatus excludedStatus,
            Collection<EventVisibility> visibilities,
            Pageable pageable);
}
