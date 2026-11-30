package com.example.Auth.api.controller;

import com.example.Auth.api.annotation.CurrentUserId;
import com.example.Auth.api.dto.UserDTO;
import com.example.Auth.api.dto.request.UpdateProfileRequest;
import com.example.Auth.application.service.interfaces.IUserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;

@Slf4j
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final IUserService userService;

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
    @Operation(summary = "Delete current user account")
    @SecurityRequirement(name = "Bearer Authentication")
    public ResponseEntity<Void> deleteAccount(@CurrentUserId String userId) {
        log.info("  Deleting account for user: {}", userId);
        userService.deleteUser(userId);
        log.info("  Account deleted successfully");
        return ResponseEntity.noContent().build();
    }
}