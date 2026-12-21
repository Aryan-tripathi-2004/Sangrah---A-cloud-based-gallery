package com.example.Auth.application.service.impl;

import com.example.Auth.api.dto.UserDTO;
import com.example.Auth.api.dto.request.ChangePasswordRequest;
import com.example.Auth.api.dto.request.UpdateProfileRequest;
import com.example.Auth.api.dto.response.PublicProfileResponse;
import com.example.Auth.api.dto.response.UserWrapperResponse;
import com.example.Auth.api.dto.response.UsernameAvailabilityResponse;
import com.example.Auth.application.service.interfaces.IAccountNotificationService;
import com.example.Auth.application.service.interfaces.IAccountPurgeCoordinator;
import com.example.Auth.application.service.interfaces.IUserService;
import com.example.Auth.infrastructure.client.MediaServiceClient;
import com.example.Auth.infrastructure.client.dto.MediaUploadResponse;
import com.example.Auth.infrastructure.mapper.AuthMapper;
import com.example.Auth.infrastructure.persistence.document.UserDocument;
import com.example.Auth.infrastructure.persistence.repository.RefreshTokenRepository;
import com.example.Auth.infrastructure.persistence.repository.UserRepository;
import com.example.Auth.shared.enums.UserStatus;
import com.example.Auth.shared.exception.DomainValidationException;
import com.example.Auth.shared.exception.ResourceNotFoundException;
import com.example.Auth.shared.util.PurgeWindowGuard;
import com.example.Auth.shared.util.UsernameValidator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements IUserService {

    private static final long MAX_AVATAR_BYTES = 10L * 1024L * 1024L;
    private static final int MAX_BATCH_USER_IDS = 200;
    private static final Set<String> ALLOWED_AVATAR_MIME_TYPES = Set.of(
            "image/jpeg", "image/jpg", "image/png", "image/gif", "image/webp", "image/heic", "image/heif"
    );

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthMapper authMapper;
    private final MediaServiceClient mediaServiceClient;
    private final PasswordEncoder passwordEncoder;
    private final PurgeWindowGuard purgeWindowGuard;
    private final IAccountPurgeCoordinator accountPurgeCoordinator;
    private final IAccountNotificationService accountNotificationService;

    @Override
    public UserDTO getUserById(String userId) {
        log.info("📋 Fetching user profile for userId: {}", userId);
        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> {
                    log.warn("❌ User not found with id: {}", userId);
                    return new ResourceNotFoundException("User not found");
                });
        log.info("✅ User found: {}", user.getEmail());
        return authMapper.toUserDTO(user);
    }

    @Override
    public UserDTO getUserByEmail(String email) {
        log.info("📋 Fetching user profile for email: {}", email);
        UserDocument user = userRepository.findByEmail(email)
                .orElseThrow(() -> {
                    log.warn("❌ User not found with email: {}", email);
                    return new ResourceNotFoundException("User not found with email: " + email);
                });
        log.info("✅ User found with email: {}", email);
        return authMapper.toUserDTO(user);
    }

    @Override
    public UsernameAvailabilityResponse checkUsernameAvailability(String username) {
        if (!UsernameValidator.isValidFormatAndUnreserved(username)) {
            return new UsernameAvailabilityResponse(false, "",
                    "Username must be 3-24 characters using letters, numbers, '.', '_', or '-' and cannot be reserved");
        }
        String lower = UsernameValidator.toLowerKey(username);
        boolean available = !userRepository.existsByUsernameLower(lower);
        return new UsernameAvailabilityResponse(
                available,
                lower,
                available ? "Username is available" : "Username is already taken"
        );
    }

    @Override
    public PublicProfileResponse getPublicProfileByUsername(String username) {
        return getPublicProfileByUsername(username, null);
    }

    @Override
    public PublicProfileResponse getPublicProfileByUsername(String username, String viewerUserId) {
        if (username == null || username.isBlank()) {
            throw new ResourceNotFoundException("User not found");
        }
        String lower = UsernameValidator.toLowerKey(username);
        UserDocument user = userRepository.findByUsernameLower(lower)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: @" + username));

        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new ResourceNotFoundException("User not found: @" + username);
        }

        boolean isPublic = Boolean.TRUE.equals(user.getIsProfilePublic());
        boolean isOwner = viewerUserId != null && !viewerUserId.isBlank() && viewerUserId.equals(user.getId());
        if (!isPublic && !isOwner) {
            return new PublicProfileResponse(null, user.getUsername(), null, null, null, false);
        }
        return new PublicProfileResponse(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getBio(),
                user.getAvatarUrl(),
                isPublic
        );
    }

    @Override
    public Map<String, UserDTO> getUsersByIds(Collection<String> userIds) {
        if (userIds == null || userIds.isEmpty()) {
            return Map.of();
        }
        Set<String> distinctIds = userIds.stream()
                .filter(id -> id != null && !id.isBlank())
                .limit(MAX_BATCH_USER_IDS)
                .collect(Collectors.toSet());
        if (distinctIds.isEmpty()) {
            return Map.of();
        }
        Map<String, UserDTO> result = new LinkedHashMap<>();
        for (UserDocument doc : userRepository.findAllById(distinctIds)) {
            if (doc.getId() != null) {
                result.put(doc.getId(), authMapper.toUserDTO(doc));
            }
        }
        return result;
    }

    @Override
    @Transactional
    public UserDTO updateUser(String userId, UpdateProfileRequest updateRequest) {
        log.info("📝 Updating user profile for userId: {}", userId);
        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> {
                    log.warn("❌ User not found with id: {}", userId);
                    return new ResourceNotFoundException("User not found");
                });

        if (updateRequest.displayName() != null && !updateRequest.displayName().isBlank()) {
            String sanitizedName = sanitizeDisplayName(updateRequest.displayName());
            user.setDisplayName(sanitizedName);
            log.info("✏️ Updated displayName to: {}", sanitizedName);
        }

        if (updateRequest.bio() != null) {
            user.setBio(updateRequest.bio().trim());
            log.info("✏️ Updated bio");
        }

        if (updateRequest.avatarUrl() != null && !updateRequest.avatarUrl().isBlank()) {
            String validatedAvatarUrl = validateAvatarUrl(updateRequest.avatarUrl());
            user.setAvatarUrl(validatedAvatarUrl);
            log.info("✏️ Updated avatarUrl");
        }

        if (updateRequest.username() != null && !updateRequest.username().isBlank()) {
            String validatedUsername = UsernameValidator.normalizeAndValidate(updateRequest.username());
            String lower = UsernameValidator.toLowerKey(validatedUsername);
            if (!lower.equals(user.getUsernameLower()) && userRepository.existsByUsernameLower(lower)) {
                throw new DomainValidationException("Username is already taken: " + validatedUsername);
            }
            user.setUsername(validatedUsername);
            user.setUsernameLower(lower);
        }

        if (updateRequest.isProfilePublic() != null) {
            user.setIsProfilePublic(updateRequest.isProfilePublic());
        }

        user.setUpdatedAt(Instant.now());
        user = userRepository.save(user);
        log.info("✅ User profile updated successfully");

        return authMapper.toUserDTO(user);
    }

    @Override
    public void changePassword(String userId, ChangePasswordRequest request) {
        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new DomainValidationException("Current password is incorrect");
        }
        if (request.currentPassword().equals(request.newPassword())) {
            throw new DomainValidationException("New password must differ from your current password");
        }

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        user.incrementAuthVersion();
        user.setUpdatedAt(Instant.now());
        userRepository.save(user);

        refreshTokenRepository.deleteByUserId(userId);
        accountNotificationService.notifyAccountEvent(
                userId,
                user.getEmail(),
                "PASSWORD_CHANGED",
                "Your Sangrah account password was changed. Active sessions were signed out for security."
        );
    }

    @Override
    public UserDTO uploadProfilePicture(String userId, MultipartFile file) {
        log.info("📸 Uploading profile picture for user: {}", userId);
        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> {
                    log.warn("❌ User not found with id: {}", userId);
                    return new ResourceNotFoundException("User not found");
                });

        validateAvatarUpload(file);

        String oldMediaId = null;
        if (user.getAvatarUrl() != null && user.getAvatarUrl().contains("/api/v1/media/")) {
            oldMediaId = user.getAvatarUrl().substring(user.getAvatarUrl().lastIndexOf('/') + 1);
        }

        String displayName = sanitizeDisplayNameOrFallback(user.getDisplayName(), user.getEmail());

        MediaUploadResponse mediaResponse = mediaServiceClient.uploadMedia(
                file,
                "PROFILE_PICTURE",
                userId,
                "Profile Pictures",
                userId,
                displayName,
                "OWNER",
                userId
        );

        String mediaId = mediaResponse.resolvedMediaId();
        String avatarUrl = "/api/v1/media/" + mediaId;
        user.setAvatarUrl(avatarUrl);
        user.setUpdatedAt(Instant.now());
        try {
            user = userRepository.save(user);
        } catch (Exception ex) {
            try {
                mediaServiceClient.deleteMedia(mediaId, userId, displayName);
            } catch (Exception cleanupEx) {
                log.error("Failed compensating avatar cleanup for media {}: {}", mediaId, cleanupEx.getMessage(), cleanupEx);
            }
            throw ex;
        }

        // Soft-delete replaced avatar so it stops continuous storage billing and appears in Recycle Bin
        if (oldMediaId != null && !oldMediaId.isBlank() && !oldMediaId.equalsIgnoreCase(mediaId)) {
            try {
                mediaServiceClient.deleteMedia(oldMediaId, userId, displayName);
                log.info("🗑️ Replaced avatar {} soft-deleted to Recycle Bin for user {}", oldMediaId, userId);
            } catch (Exception ex) {
                log.warn("⚠️ Failed to soft-delete replaced avatar {}: {}", oldMediaId, ex.getMessage());
            }
        }

        log.info("✅ Avatar updated successfully for user {}: {}", userId, avatarUrl);
        return authMapper.toUserDTO(user);
    }

    @Override
    public void deleteUser(String userId) {
        deleteUser(userId, false);
    }

    @Override
    public void deleteUser(String userId, boolean immediate) {
        log.info("🗑️ Processing account deletion for userId: {} (immediate={})", userId, immediate);
        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> {
                    log.warn("❌ User not found with id: {}", userId);
                    return new ResourceNotFoundException("User not found");
                });

        if (immediate) {
            Instant now = Instant.now();
            user.setStatus(UserStatus.DELETED);
            user.incrementAuthVersion();
            user.setUpdatedAt(now);
            userRepository.save(user);
            refreshTokenRepository.deleteByUserId(userId);
            accountPurgeCoordinator.enqueuePurgeJob(userId);

            if (accountPurgeCoordinator.executePurgeJob(userId)) {
                accountPurgeCoordinator.finalizeUserTombstone(userId);
                log.info("✅ User account permanently purged across services: {}", userId);
            } else {
                log.warn("⏳ User {} tombstoned as DELETED; durable purge retry queued for failed downstream service(s)", userId);
            }
            return;
        }

        purgeWindowGuard.assertNotInNightlyPurgeWindow("Scheduling account deletion");
        Instant now = Instant.now();
        Instant purgeDeadline = purgeWindowGuard.currentDayPurgeDeadline();
        user.setStatus(UserStatus.PENDING_DELETION);
        user.setDeletionRequestedAt(now);
        user.setScheduledPurgeAt(purgeDeadline);
        user.incrementAuthVersion();
        user.setUpdatedAt(now);
        userRepository.save(user);

        refreshTokenRepository.deleteByUserId(userId);
        accountNotificationService.notifyAccountEvent(
                userId,
                user.getEmail(),
                "ACCOUNT_DELETION_SCHEDULED",
                "Your Sangrah account is scheduled for permanent deletion at 11:55 PM IST today. Log in before 11:55 PM IST to recover it."
        );
        log.info("✅ User account marked PENDING_DELETION until {}: {}", purgeDeadline, userId);
    }

    @Override
    public UserWrapperResponse getUserWrapperById(String userId) {
        log.info("🔍 Fetching user wrapper by userId: {}", userId);
        UserDTO user = getUserById(userId);
        return new UserWrapperResponse(user, "success", null);
    }

    @Override
    public UserWrapperResponse getUserWrapperByEmail(String email) {
        log.info("🔍 Fetching user wrapper by email: {}", email);
        UserDTO user = getUserByEmail(email);
        return new UserWrapperResponse(user, "success", null);
    }

    @Override
    public UserWrapperResponse findUserWrapper(String id, String email) {
        log.info("🔍 Finding user wrapper | id: {}, email: {}", id, email);
        if (email != null && !email.isBlank()) {
            return getUserWrapperByEmail(email);
        }
        if (id != null && !id.isBlank()) {
            return getUserWrapperById(id);
        }
        throw new IllegalArgumentException("Either 'id' or 'email' must be provided");
    }

    private void validateAvatarUpload(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new DomainValidationException("Avatar file must not be empty");
        }
        if (file.getSize() > MAX_AVATAR_BYTES) {
            throw new DomainValidationException("Avatar file exceeds 10 MB limit");
        }
        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_AVATAR_MIME_TYPES.contains(contentType.toLowerCase(Locale.ROOT))) {
            throw new DomainValidationException("Avatar must be an image (JPEG, PNG, GIF, WebP, HEIC)");
        }
    }

    private String sanitizeDisplayName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new DomainValidationException("Display name must not be blank");
        }
        if (raw.indexOf('\r') >= 0 || raw.indexOf('\n') >= 0) {
            throw new DomainValidationException("Display name contains invalid line break characters");
        }
        String cleaned = raw.replaceAll("[\\p{Cntrl}]", "").trim();
        if (cleaned.isBlank() || cleaned.length() > 50) {
            throw new DomainValidationException("Display name must be between 1 and 50 characters");
        }
        return cleaned;
    }

    private String sanitizeDisplayNameOrFallback(String displayName, String fallbackEmail) {
        String candidate = (displayName != null && !displayName.isBlank()) ? displayName : fallbackEmail;
        return candidate != null ? candidate.replaceAll("[\\r\\n\\p{Cntrl}]", "").trim() : "User";
    }

    private String validateAvatarUrl(String rawUrl) {
        String trimmed = rawUrl.trim();
        if (trimmed.indexOf('\r') >= 0 || trimmed.indexOf('\n') >= 0) {
            throw new DomainValidationException("Invalid avatar URL");
        }
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (trimmed.startsWith("/api/v1/media/") || lower.startsWith("https://") || lower.startsWith("http://")) {
            return trimmed;
        }
        throw new DomainValidationException("Avatar URL must use an approved media path or http(s) scheme");
    }
}
