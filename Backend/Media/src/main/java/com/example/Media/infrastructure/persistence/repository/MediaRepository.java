package com.example.Media.infrastructure.persistence.repository;

import com.example.Media.infrastructure.persistence.document.MediaDocument;
import com.example.Media.shared.enums.ClassificationTag;
import com.example.Media.shared.enums.MediaDomain;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.Aggregation;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface MediaRepository extends MongoRepository<MediaDocument, String> {

    // Find active duplicate within the same user, domain, and optional entity reference
    Optional<MediaDocument> findFirstByUserIdAndDomainAndEntityRefIdAndChecksumSha256AndDeletedAtIsNull(
            String userId, MediaDomain domain, String entityRefId, String checksumSha256);

    Optional<MediaDocument> findFirstByUserIdAndDomainAndEntityRefIdIsNullAndChecksumSha256AndDeletedAtIsNull(
            String userId, MediaDomain domain, String checksumSha256);

    Optional<MediaDocument> findFirstByUserIdAndDomainAndEntityRefIdAndClassificationTagAndChecksumSha256AndDeletedAtIsNull(
            String userId, MediaDomain domain, String entityRefId, ClassificationTag classificationTag, String checksumSha256);

    Optional<MediaDocument> findFirstByUserIdAndDomainAndEntityRefIdIsNullAndClassificationTagAndChecksumSha256AndDeletedAtIsNull(
            String userId, MediaDomain domain, ClassificationTag classificationTag, String checksumSha256);

    // Find all media for a user in a domain
    List<MediaDocument> findByUserIdAndDomainAndDeletedAtIsNull(String userId, MediaDomain domain);

    // Paginated find all media for a user in a domain
    Page<MediaDocument> findByUserIdAndDomainAndDeletedAtIsNull(String userId, MediaDomain domain, Pageable pageable);

    // Find all media for a user across all domains
    List<MediaDocument> findByUserIdAndDeletedAtIsNull(String userId);

    // Paginated find all media for a user across all domains
    Page<MediaDocument> findByUserIdAndDeletedAtIsNull(String userId, Pageable pageable);

    // Find media by ID (check if exists and not deleted)
    Optional<MediaDocument> findByIdAndDeletedAtIsNull(String id);

    // Find media by domain and entity reference
    List<MediaDocument> findByDomainAndEntityRefIdAndDeletedAtIsNull(MediaDomain domain, String entityRefId);

    // Find all media (including deleted) for recovery purposes
    List<MediaDocument> findByUserId(String userId);

    void deleteAllByUserId(String userId);

    // Find media by storage key
    Optional<MediaDocument> findByStorageKey(String storageKey);

    // Find soft-deleted media older than cutoff date that still have a storage key attached
    List<MediaDocument> findByDeletedAtBeforeAndStorageKeyIsNotNull(Instant cutoffDate);

    Page<MediaDocument> findByDeletedAtBeforeAndStorageKeyIsNotNull(Instant cutoffDate, Pageable pageable);

    // Count active media for a user
    long countByUserIdAndDeletedAtIsNull(String userId);

    // Count active media in a domain for a user
    long countByUserIdAndDomainAndDeletedAtIsNull(String userId, MediaDomain domain);

    // Soft-deleted media with storageKey still present (nightly 11:55 PM physical purge targets)
    List<MediaDocument> findByDeletedAtIsNotNullAndStorageKeyIsNotNull();

    Page<MediaDocument> findByDeletedAtIsNotNullAndStorageKeyIsNotNull(Pageable pageable);

    // Recycle bin items: soft-deleted, NOT yet permanently purged
    Page<MediaDocument> findByUserIdAndDeletedAtIsNotNullAndPermanentlyDeletedAtIsNull(String userId, Pageable pageable);

    List<MediaDocument> findByUserIdAndDeletedAtIsNotNullAndPermanentlyDeletedAtIsNull(String userId);

    List<MediaDocument> findByUserIdAndDeletedAtBetweenAndPermanentlyDeletedAtIsNull(String userId, Instant start, Instant end);

    Optional<MediaDocument> findByIdAndUserId(String id, String userId);

    /**
     * Compute total active storage consumption in bytes directly in MongoDB aggregation pipeline.
     */
    @Aggregation(pipeline = {
        "{ '$match': { 'userId': ?0, 'deletedAt': null } }",
        "{ '$group': { '_id': null, 'totalBytes': { '$sum': '$sizeBytes' } } }"
    })
    Long sumSizeBytesByUserIdAndDeletedAtIsNull(String userId);
}
