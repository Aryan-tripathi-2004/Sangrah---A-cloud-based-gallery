package com.example.Event.infrastructure.client;

import com.example.Event.infrastructure.client.dto.AuthUserLookupResponse;
import com.example.Event.shared.exception.DomainValidationException;
import com.example.Event.shared.exception.ResourceNotFoundException;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Integration service for user identity lookups against Auth Service.
 * Decouples domain validation, exception translation, and fallback mapping
 * from the declarative Feign HTTP contract (adhering to SRP).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserIntegrationService {

    private static final Pattern HEX_OBJECT_ID_PATTERN = Pattern.compile("^[0-9a-fA-F]{24}$");
    private static final String DEFAULT_USER_DISPLAY_NAME = "User";

    private final UserServiceClient userServiceClient;

    public record UserProfile(String userId, String displayName, String email, String avatarUrl, String username) {
        public UserProfile(String userId, String displayName, String email, String avatarUrl) {
            this(userId, displayName, email, avatarUrl, null);
        }
    }

    public boolean isUserProfilePublic(String userId) {
        if (userId == null || userId.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(userServiceClient.isUserProfilePublic(userId));
        } catch (Exception ex) {
            log.warn("Failed checking public profile flag for user {}: {}", userId, ex.getMessage());
            return false;
        }
    }

    public UserProfile getUserProfile(String userId) {
        if (userId == null || userId.isBlank()) {
            return new UserProfile(userId, "Unknown", null, null, null);
        }

        try {
            log.debug("Fetching full user profile from Auth Service for id: {}", userId);
            AuthUserLookupResponse response = userServiceClient.findUser(userId, null);
            if (response != null) {
                return toUserProfile(userId, response);
            }
        } catch (FeignException e) {
            log.error("Network error fetching user profile for {}: {}", userId, e.getMessage(), e);
        } catch (Exception e) {
            log.error("Unexpected error fetching user profile for {}: {}", userId, e.getMessage(), e);
        }

        return new UserProfile(userId, DEFAULT_USER_DISPLAY_NAME, null, null, null);
    }

    /**
     * Resolves user profiles for a batch of distinct user IDs in a single Auth lookup,
     * preserving safe fallback entries for missing IDs or transient failures.
     */
    public Map<String, UserProfile> getUserProfiles(Collection<String> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        Set<String> distinctIds = new LinkedHashSet<>();
        for (String id : userIds) {
            if (id != null && !id.isBlank() && !"unknown".equalsIgnoreCase(id)) {
                distinctIds.add(id);
            }
        }
        if (distinctIds.isEmpty()) {
            return Map.of();
        }

        Map<String, UserProfile> resolved = new LinkedHashMap<>();
        try {
            Map<String, AuthUserLookupResponse> remote = userServiceClient.findUsersBatch(distinctIds);
            if (remote != null) {
                for (Map.Entry<String, AuthUserLookupResponse> entry : remote.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() != null) {
                        resolved.put(entry.getKey(), toUserProfile(entry.getKey(), entry.getValue()));
                    }
                }
            }
        } catch (FeignException e) {
            log.error("Network error fetching batch user profiles ({} ids): {}", distinctIds.size(), e.getMessage());
        } catch (Exception e) {
            log.error("Unexpected error fetching batch user profiles ({} ids): {}", distinctIds.size(), e.getMessage());
        }

        for (String id : distinctIds) {
            resolved.putIfAbsent(id, new UserProfile(id, DEFAULT_USER_DISPLAY_NAME, null, null, null));
        }
        return resolved;
    }

    private UserProfile toUserProfile(String fallbackUserId, AuthUserLookupResponse response) {
        String resolvedName = sanitizeDisplayName(response.resolvedDisplayName());
        return new UserProfile(
                response.resolvedUserId() != null ? response.resolvedUserId() : fallbackUserId,
                resolvedName,
                response.resolvedEmail(),
                response.resolvedAvatarUrl(),
                response.resolvedUsername()
        );
    }

    public String getUserIdByEmail(String email) {
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("Email cannot be null or empty");
        }

        try {
            log.debug("Fetching user ID by email: {}", email);
            AuthUserLookupResponse response = userServiceClient.findUser(null, email);
            if (response != null) {
                String userId = response.resolvedUserId();
                if (userId != null && !userId.isBlank()) {
                    log.info("Resolved userId {} for email {}", userId, email);
                    return userId;
                }
            }
        } catch (FeignException e) {
            log.error("Network error fetching user ID for email {}: {}", email, e.getMessage(), e);
            throw new DomainValidationException("Unable to verify user identity against Auth Service.");
        } catch (Exception e) {
            log.error("Unexpected error fetching user ID for email {}: {}", email, e.getMessage(), e);
            throw new DomainValidationException("Unable to process user lookup.");
        }

        throw new ResourceNotFoundException("Could not find user with email: " + email);
    }

    public String getUserDisplayName(String userId) {
        return getUserProfile(userId).displayName();
    }

    private String sanitizeDisplayName(String rawDisplayName) {
        if (rawDisplayName == null || rawDisplayName.isBlank()) {
            return DEFAULT_USER_DISPLAY_NAME;
        }
        String trimmed = rawDisplayName.trim();
        if (trimmed.contains("@") || HEX_OBJECT_ID_PATTERN.matcher(trimmed).matches()) {
            return DEFAULT_USER_DISPLAY_NAME;
        }
        return trimmed;
    }

    public String getUserEmail(String userId) {
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("UserId cannot be null or empty");
        }

        try {
            log.debug("Fetching user info from Auth Service for id: {}", userId);
            AuthUserLookupResponse response = userServiceClient.findUser(userId, null);
            if (response != null) {
                String email = response.resolvedEmail();
                if (email != null && !email.isBlank()) {
                    return email;
                }
            }
        } catch (FeignException e) {
            log.error("Network error fetching user email for {}: {}", userId, e.getMessage(), e);
            throw new DomainValidationException("Unable to verify user identity against Auth Service.");
        } catch (Exception e) {
            log.error("Unexpected error fetching user email for {}: {}", userId, e.getMessage(), e);
            throw new DomainValidationException("Unable to process user lookup.");
        }

        throw new ResourceNotFoundException("Could not find email for userId: " + userId);
    }
}
