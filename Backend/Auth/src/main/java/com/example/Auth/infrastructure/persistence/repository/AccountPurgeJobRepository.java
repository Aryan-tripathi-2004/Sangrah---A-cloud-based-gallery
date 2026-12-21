package com.example.Auth.infrastructure.persistence.repository;

import com.example.Auth.infrastructure.persistence.document.AccountPurgeJobDocument;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface AccountPurgeJobRepository extends MongoRepository<AccountPurgeJobDocument, String> {

    Optional<AccountPurgeJobDocument> findByUserId(String userId);

    List<AccountPurgeJobDocument> findByStatusInAndNextRetryAtLessThanEqual(
            Collection<String> statuses, Instant deadline, Pageable pageable);

    void deleteByUserId(String userId);
}
