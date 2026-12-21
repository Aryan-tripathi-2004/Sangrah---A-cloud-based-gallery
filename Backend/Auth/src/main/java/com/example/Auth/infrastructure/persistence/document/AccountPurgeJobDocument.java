package com.example.Auth.infrastructure.persistence.document;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.annotation.Version;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Durable saga tracking per-service purge acknowledgments so Auth user records
 * are only removed after all downstream services confirm user data removal.
 */
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("account_purge_jobs")
public class AccountPurgeJobDocument {

    @Id
    private String id;

    @Indexed(unique = true)
    private String userId;

    @Builder.Default
    private Map<String, Boolean> completedServices = new LinkedHashMap<>();

    @Builder.Default
    private String status = "PENDING";

    @Builder.Default
    private int attempts = 0;

    private Instant nextRetryAt;
    private String lastError;
    private Instant createdAt;
    private Instant updatedAt;

    @Version
    private Long version;
}
