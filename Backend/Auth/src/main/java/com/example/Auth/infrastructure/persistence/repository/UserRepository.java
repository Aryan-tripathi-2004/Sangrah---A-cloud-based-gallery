package com.example.Auth.infrastructure.persistence.repository;

import com.example.Auth.infrastructure.persistence.document.UserDocument;
import com.example.Auth.shared.enums.UserStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Repository for User persistence in MongoDB.
 * Provides CRUD operations and custom queries for User entities.
 */
@Repository
public interface UserRepository extends MongoRepository<UserDocument, String> {
    /**
     * Find a user by email address
     */
    Optional<UserDocument> findByEmail(String email);

    /**
     * Check if user exists by email
     */
    boolean existsByEmail(String email);

    /**
     * Find a user by display name
     */
    Optional<UserDocument> findByDisplayName(String displayName);

    Optional<UserDocument> findByUsernameLower(String usernameLower);

    boolean existsByUsernameLower(String usernameLower);

    Page<UserDocument> findByStatusAndScheduledPurgeAtLessThanEqual(
            UserStatus status, Instant deadline, Pageable pageable);

    List<UserDocument> findByStatus(UserStatus status);
}
