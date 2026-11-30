package com.example.Media.infrastructure.persistence.repository;

import com.example.Media.infrastructure.persistence.document.MediaTagDocument;
import org.springframework.data.mongodb.repository.MongoRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface MediaTagRepository extends MongoRepository<MediaTagDocument, String> {
    List<MediaTagDocument> findByUserId(String userId);
    Optional<MediaTagDocument> findByUserIdAndName(String userId, String name);
    void deleteByUserIdAndName(String userId, String name);
    boolean existsByUserIdAndName(String userId, String name);
}
