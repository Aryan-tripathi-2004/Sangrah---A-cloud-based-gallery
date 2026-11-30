package com.example.Auth.application.service.impl;

import com.example.Auth.api.dto.UserDTO;
import com.example.Auth.api.dto.request.UpdateProfileRequest;
import com.example.Auth.api.dto.response.UserWrapperResponse;
import com.example.Auth.application.service.interfaces.IUserService;
import com.example.Auth.infrastructure.client.MediaServiceClient;
import com.example.Auth.infrastructure.client.dto.MediaUploadResponse;
import com.example.Auth.infrastructure.mapper.AuthMapper;
import com.example.Auth.infrastructure.persistence.document.UserDocument;
import com.example.Auth.infrastructure.persistence.repository.RefreshTokenRepository;
import com.example.Auth.infrastructure.persistence.repository.UserRepository;
import com.example.Auth.shared.exception.DomainValidationException;
import com.example.Auth.shared.exception.ResourceNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;
import java.util.Locale;
import java.util.Set;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements IUserService {

    private static final long MAX_AVATAR_BYTES = 10L * 1024L * 1024L;
    private static final Set<String> ALLOWED_AVATAR_MIME_TYPES = Set.of(
            "image/jpeg", "image/jpg", "image/png", "image/gif", "image/webp", "image/heic", "image/heif"
    );

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuthMapper authMapper;
    private final MediaServiceClient mediaServiceClient;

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

        user.setUpdatedAt(Instant.now());
        user = userRepository.save(user);
        log.info("✅ User profile updated successfully");

        return authMapper.toUserDTO(user);
    }

    @Override
    @Transactional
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
    @Transactional
    public void deleteUser(String userId) {
        log.info("🗑️ Deleting user account for userId: {}", userId);
        UserDocument user = userRepository.findById(userId)
                .orElseThrow(() -> {
                    log.warn("❌ User not found with id: {}", userId);
                    return new ResourceNotFoundException("User not found");
                });

        refreshTokenRepository.deleteByUserId(userId);
        log.info("🔒 Refresh tokens revoked for userId: {}", userId);

        userRepository.delete(user);
        log.info("✅ User account deleted: {}", userId);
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
