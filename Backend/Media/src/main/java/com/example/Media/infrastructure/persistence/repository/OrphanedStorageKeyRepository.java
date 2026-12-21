package com.example.Media.infrastructure.persistence.repository;

import com.example.Media.infrastructure.persistence.document.OrphanedStorageKeyDocument;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface OrphanedStorageKeyRepository extends MongoRepository<OrphanedStorageKeyDocument, String> {

    Optional<OrphanedStorageKeyDocument> findByStorageKey(String storageKey);

    Page<OrphanedStorageKeyDocument> findByStatusAndNextRetryAtLessThanEqual(
            String status, Instant deadline, Pageable pageable);
}
