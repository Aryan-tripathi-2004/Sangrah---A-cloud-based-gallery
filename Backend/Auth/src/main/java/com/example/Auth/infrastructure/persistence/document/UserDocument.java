package com.example.Auth.infrastructure.persistence.document;

import com.example.Auth.shared.enums.Role;
import com.example.Auth.shared.enums.UserStatus;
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
import java.util.Set;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("users")
public class UserDocument {
    @Id
    private String id;

    @Indexed(unique = true)
    private String email;

    private String passwordHash;
    private String displayName;
    private String username;

    @Indexed(unique = true)
    private String usernameLower;

    @Builder.Default
    private Boolean isProfilePublic = false;

    private String bio;
    private String avatarUrl;

    private UserStatus status;
    private Instant deletionRequestedAt;
    private Instant scheduledPurgeAt;

    /** Monotonic session epoch bumped on password change, deletion scheduling, and account recovery. */
    @Builder.Default
    private Long authVersion = 1L;

    /** Strongly-typed roles — replaces {@code Set<String>}. */
    private Set<Role> roles;

    private Instant createdAt;
    private Instant updatedAt;

    /** Optimistic locking field managed by Spring Data MongoDB. */
    @Version
    private Long version;

    public long resolvedAuthVersion() {
        return authVersion != null ? authVersion : 1L;
    }

    public void incrementAuthVersion() {
        this.authVersion = resolvedAuthVersion() + 1L;
    }
}
