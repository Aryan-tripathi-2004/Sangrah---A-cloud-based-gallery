package com.example.Event.infrastructure.persistence.repository;

import com.example.Event.infrastructure.persistence.document.EventActivityLogDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;

@Repository
public interface EventActivityLogRepository extends MongoRepository<EventActivityLogDocument, String> {

    Page<EventActivityLogDocument> findByOwnerUserId(String ownerUserId, Pageable pageable);

    Page<EventActivityLogDocument> findByOwnerUserIdAndEventId(String ownerUserId, String eventId, Pageable pageable);

    @Query("{ 'ownerUserId': ?0, 'timestamp': { '$gte': ?1, '$lte': ?2 } }")
    Page<EventActivityLogDocument> findByOwnerUserIdAndTimestampBetween(
            String ownerUserId, Instant start, Instant end, Pageable pageable);

    @Query("{ 'ownerUserId': ?0, 'eventId': ?1, 'timestamp': { '$gte': ?2, '$lte': ?3 } }")
    Page<EventActivityLogDocument> findByOwnerUserIdAndEventIdAndTimestampBetween(
            String ownerUserId, String eventId, Instant start, Instant end, Pageable pageable);

    List<EventActivityLogDocument> findByEventIdOrderByTimestampDesc(String eventId);

    Page<EventActivityLogDocument> findByEventIdOrderByTimestampDesc(String eventId, Pageable pageable);

    void deleteAllByEventId(String eventId);

    void deleteAllByOwnerUserId(String ownerUserId);
}
