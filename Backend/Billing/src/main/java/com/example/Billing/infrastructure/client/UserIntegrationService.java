package com.example.Billing.infrastructure.client;

import com.example.Billing.infrastructure.client.dto.AuthUserResponse;
import com.example.Billing.infrastructure.client.dto.AuthUserResponse.AuthUserDataResponse;
import feign.FeignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.regex.Pattern;

/**
 * Stateless service for resolving user display profiles (display name, avatar URL)
 * via AuthServiceClient on a per-request basis with resilient fallback sanitization.
 * Prevents raw email addresses and raw MongoDB ObjectIds from leaking into UI responses.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserIntegrationService {

    private static final Pattern HEX_OBJECT_ID_PATTERN = Pattern.compile("^[0-9a-fA-F]{24}$");

    private final AuthServiceClient authServiceClient;

    public record UserProfileDTO(String id, String displayName, String email, String avatarUrl) {}

    public record UserLookupKey(String userId, String rawNameOrEmail) {}

    /**
     * Concurrently resolves unique uncached user profiles for a single request and stores
     * them into the caller-owned {@code requestScopedProfiles} map.
     */
    public void preResolveUsers(
            Collection<UserLookupKey> keys,
            Map<String, UserProfileDTO> requestScopedProfiles,
            Executor executor) {
        if (keys == null || keys.isEmpty() || requestScopedProfiles == null) {
            return;
        }
        Map<String, UserLookupKey> uniqueMissing = new LinkedHashMap<>();
        for (UserLookupKey k : keys) {
            if (k == null) {
                continue;
            }
            String cacheKey = (k.userId() != null && !k.userId().isBlank())
                    ? k.userId().trim()
                    : (k.rawNameOrEmail() != null && !k.rawNameOrEmail().isBlank() ? k.rawNameOrEmail().trim() : null);
            if (cacheKey != null && !requestScopedProfiles.containsKey(cacheKey)) {
                uniqueMissing.putIfAbsent(cacheKey, k);
            }
        }
        if (uniqueMissing.isEmpty()) {
            return;
        }
        Map<String, UserProfileDTO> resolvedBatch = new ConcurrentHashMap<>();
        if (executor != null && uniqueMissing.size() > 1) {
            List<CompletableFuture<Void>> futures = uniqueMissing.entrySet().stream()
                    .map(entry -> CompletableFuture.runAsync(() -> {
                        UserProfileDTO dto = resolveUser(entry.getValue().userId(), entry.getValue().rawNameOrEmail());
                        resolvedBatch.put(entry.getKey(), dto);
                        if (dto.id() != null && !dto.id().isBlank()) {
                            resolvedBatch.putIfAbsent(dto.id(), dto);
                        }
                    }, executor))
                    .toList();
            CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
        } else {
            uniqueMissing.forEach((cacheKey, lookup) -> {
                UserProfileDTO dto = resolveUser(lookup.userId(), lookup.rawNameOrEmail());
                resolvedBatch.put(cacheKey, dto);
                if (dto.id() != null && !dto.id().isBlank()) {
                    resolvedBatch.putIfAbsent(dto.id(), dto);
                }
            });
        }
        requestScopedProfiles.putAll(resolvedBatch);
    }

    /**
     * Resolves user identity per request, optionally deduplicating duplicate lookups
     * inside a caller-owned request-scoped map (never retained across requests).
     */
    public UserProfileDTO resolveUser(String userId, String rawNameOrEmail, Map<String, UserProfileDTO> requestScopedProfiles) {
        String key = (userId != null && !userId.isBlank()) ? userId.trim() : (rawNameOrEmail != null ? rawNameOrEmail.trim() : null);
        if (requestScopedProfiles != null && key != null && requestScopedProfiles.containsKey(key)) {
            return requestScopedProfiles.get(key);
        }
        UserProfileDTO resolved = resolveUser(userId, rawNameOrEmail);
        if (requestScopedProfiles != null) {
            if (key != null) {
                requestScopedProfiles.put(key, resolved);
            }
            if (resolved.id() != null && !resolved.id().isBlank()) {
                requestScopedProfiles.put(resolved.id(), resolved);
            }
        }
        return resolved;
    }

    public UserProfileDTO resolveUser(String userId, String rawNameOrEmail) {
        AuthUserDataResponse authData = null;

        // 1. Try resolving by userId if valid
        if (userId != null && !userId.isBlank()) {
            authData = fetchUserById(userId.trim());
        }

        // 2. If not found by userId, try rawNameOrEmail if it looks like an ObjectId or email
        if (authData == null && rawNameOrEmail != null && !rawNameOrEmail.isBlank()) {
            String trimmed = rawNameOrEmail.trim().replace("\"", "");
            if (HEX_OBJECT_ID_PATTERN.matcher(trimmed).matches()) {
                authData = fetchUserById(trimmed);
            } else if (trimmed.contains("@")) {
                authData = fetchUserByEmail(trimmed);
            }
        }

        if (authData != null) {
            String displayName = authData.displayName();
            if (displayName == null || displayName.isBlank()) {
                displayName = sanitizeEmailToName(authData.email());
            }
            return new UserProfileDTO(
                    authData.id(),
                    displayName,
                    authData.email(),
                    authData.avatarUrl()
            );
        }

        // 3. Fallback: sanitize to avoid leaking raw email or raw hex ObjectId
        String safeName = sanitizeFallback(rawNameOrEmail, userId);
        return new UserProfileDTO(userId, safeName, null, null);
    }

    private AuthUserDataResponse fetchUserById(String id) {
        try {
            AuthUserResponse response = authServiceClient.getUserById(id);
            if (response != null && response.data() != null) {
                return response.data();
            }
        } catch (FeignException.NotFound ex) {
            log.debug("User not found by id: {}", id);
        } catch (Exception ex) {
            log.warn("Failed to fetch user by id {}: {}", id, ex.getMessage());
        }
        return null;
    }

    private AuthUserDataResponse fetchUserByEmail(String email) {
        try {
            AuthUserResponse response = authServiceClient.getUserByEmail(email);
            if (response != null && response.data() != null) {
                return response.data();
            }
        } catch (FeignException.NotFound ex) {
            log.debug("User not found by email: {}", email);
        } catch (Exception ex) {
            log.warn("Failed to fetch user by email {}: {}", email, ex.getMessage());
        }
        return null;
    }

    private String sanitizeEmailToName(String email) {
        if (email == null || email.isBlank()) {
            return "User";
        }
        String clean = email.replace("\"", "").trim();
        int atIndex = clean.indexOf('@');
        if (atIndex > 0) {
            String prefix = clean.substring(0, atIndex).replace('.', ' ').replace('_', ' ').trim();
            if (!prefix.isBlank()) {
                String[] words = prefix.split("\\s+");
                StringBuilder sb = new StringBuilder();
                for (String w : words) {
                    if (!w.isBlank()) {
                        sb.append(Character.toUpperCase(w.charAt(0)))
                          .append(w.substring(1).toLowerCase())
                          .append(" ");
                    }
                }
                return sb.toString().trim();
            }
        }
        return "User";
    }

    private String sanitizeFallback(String rawNameOrEmail, String userId) {
        if (rawNameOrEmail != null && !rawNameOrEmail.isBlank()) {
            String trimmed = rawNameOrEmail.trim().replace("\"", "");
            if (HEX_OBJECT_ID_PATTERN.matcher(trimmed).matches()) {
                return "User";
            }
            if (trimmed.contains("@")) {
                return sanitizeEmailToName(trimmed);
            }
            return trimmed;
        }
        if (userId != null && !userId.isBlank()) {
            String trimmed = userId.trim();
            if (HEX_OBJECT_ID_PATTERN.matcher(trimmed).matches()) {
                return "User";
            }
            return trimmed;
        }
        return "User";
    }
}
