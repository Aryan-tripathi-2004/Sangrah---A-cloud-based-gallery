package com.example.Auth.api.controller;

import com.example.Auth.api.annotation.CurrentUserId;
import com.example.Auth.api.dto.UserDTO;
import com.example.Auth.api.dto.request.ChangePasswordRequest;
import com.example.Auth.api.dto.request.UpdateProfileRequest;
import com.example.Auth.api.dto.response.MessageResponse;
import com.example.Auth.api.dto.response.PublicProfileResponse;
import com.example.Auth.api.dto.response.UsernameAvailabilityResponse;
import com.example.Auth.application.service.interfaces.IUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.time.Instant;

@Slf4j
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final IUserService userService;

    @GetMapping("/availability")
    @Operation(summary = "Check whether a username is available")
    public ResponseEntity<UsernameAvailabilityResponse> checkUsernameAvailability(@RequestParam String username) {
        return ResponseEntity.ok(userService.checkUsernameAvailability(username));
    }

    @GetMapping("/public/{username}")
    @Operation(summary = "Fetch public profile metadata for shareable /u/{username} view")
    public ResponseEntity<PublicProfileResponse> getPublicProfile(
            @PathVariable String username,
            Authentication authentication) {
        String viewerUserId = (authentication != null
                && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken))
                ? authentication.getName()
                : null;
        return ResponseEntity.ok(userService.getPublicProfileByUsername(username, viewerUserId));
    }

    @GetMapping("/profile")
    @Operation(summary = "Get current user profile")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<UserDTO> getProfile(@CurrentUserId String userId) {
        log.info("  Fetching profile for user: {}", userId);
        UserDTO user = userService.getUserById(userId);
        log.info("  Profile fetched successfully");
        return ResponseEntity.ok(user);
    }

    @PutMapping("/profile")
    @Operation(summary = "Update current user profile")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<UserDTO> updateProfile(
            @CurrentUserId String userId,
            @Valid @RequestBody UpdateProfileRequest updateRequest) {
        log.info("  Updating profile for user: {}", userId);
        UserDTO updatedUser = userService.updateUser(userId, updateRequest);
        log.info("  Profile updated successfully");
        return ResponseEntity.ok(updatedUser);
    }

    @PostMapping("/change-password")
    @Operation(summary = "Change current user's password and revoke active refresh sessions")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<MessageResponse> changePassword(
            @CurrentUserId String userId,
            @Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(userId, request);
        return ResponseEntity.ok(new MessageResponse("Password changed successfully", Instant.now().toString()));
    }

    @PostMapping(value = "/profile/picture", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Upload current user profile picture")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<UserDTO> uploadProfilePicture(
            @CurrentUserId String userId,
            @RequestParam("file") MultipartFile file) {
        log.info("📸 Profile picture upload request for user: {}", userId);
        UserDTO user = userService.uploadProfilePicture(userId, file);
        log.info("✅ Profile picture uploaded successfully for user: {}", userId);
        return ResponseEntity.ok(user);
    }

    @DeleteMapping("/profile")
    @Operation(summary = "Schedule account deletion (11:55 PM IST cutoff) or delete permanently right now")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<Void> deleteAccount(
            @CurrentUserId String userId,
            @RequestParam(value = "immediate", required = false, defaultValue = "false") boolean immediate) {
        log.info("  Deleting account for user: {} (immediate={})", userId, immediate);
        userService.deleteUser(userId, immediate);
        log.info("  Account deletion processed successfully");
        return ResponseEntity.noContent().build();
    }
}