package com.example.Media.infrastructure.persistence.repository;

import com.example.Media.infrastructure.persistence.document.UploadSessionDocument;
import com.example.Media.shared.enums.UploadSessionStatus;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.data.mongodb.repository.Query;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface UploadSessionRepository extends MongoRepository<UploadSessionDocument, String> {

    @Query("{ '_id': ?0, '$or': [ { 'userId': ?1 }, { 'uploaderUserId': ?1 } ] }")
    Optional<UploadSessionDocument> findByIdAndAuthorizedUser(String id, String actorUserId);

    List<UploadSessionDocument> findByExpiresAtBeforeAndStatusNot(Instant now, UploadSessionStatus status);

    List<UploadSessionDocument> findByUserId(String userId);

    void deleteAllByUserId(String userId);
}
