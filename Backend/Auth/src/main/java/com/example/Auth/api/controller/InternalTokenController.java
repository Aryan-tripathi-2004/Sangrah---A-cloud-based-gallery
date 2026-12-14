package com.example.Auth.api.controller;

import com.example.Auth.api.dto.response.TokenActiveResponse;
import com.example.Auth.application.service.interfaces.IJwtService;
import com.example.Auth.infrastructure.persistence.document.UserDocument;
import com.example.Auth.infrastructure.persistence.repository.TokenBlacklistRepository;
import com.example.Auth.infrastructure.persistence.repository.UserRepository;
import com.example.Auth.shared.enums.UserStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal-only endpoint used by ApiGateway to verify whether an access or recovery token
 * is active, unrevoked, matches the user's current authVersion, and targets an eligible account state.
 */
@RestController
@RequestMapping("/internal/api/v1/auth/token")
@RequiredArgsConstructor
@Tag(name = "Internal Token Check", description = "Internal perimeter endpoint for token revocation checks")
public class InternalTokenController {

    private static final String BEARER_PREFIX = "Bearer ";

    private final TokenBlacklistRepository tokenBlacklistRepository;
    private final IJwtService jwtService;
    private final UserRepository userRepository;

    @GetMapping("/active")
    @Operation(summary = "Check whether a Bearer token is currently active, non-blacklisted, and version-matched")
    public ResponseEntity<TokenActiveResponse> isTokenActive(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authHeader) {
        if (authHeader == null || !authHeader.startsWith(BEARER_PREFIX)) {
            return ResponseEntity.ok(new TokenActiveResponse(false));
        }
        String token = authHeader.substring(BEARER_PREFIX.length()).trim();
        if (token.isBlank() || tokenBlacklistRepository.existsByToken(token) || !jwtService.isTokenValid(token)) {
            return ResponseEntity.ok(new TokenActiveResponse(false));
        }

        String userId = jwtService.extractUserId(token);
        Long tokenAuthVersion = jwtService.extractAuthVersion(token);
        if (userId == null || userId.isBlank() || tokenAuthVersion == null) {
            return ResponseEntity.ok(new TokenActiveResponse(false));
        }

        UserDocument user = userRepository.findById(userId).orElse(null);
        if (user == null || tokenAuthVersion.longValue() != user.resolvedAuthVersion()) {
            return ResponseEntity.ok(new TokenActiveResponse(false));
        }

        String tokenType = jwtService.extractTokenType(token);
        boolean eligibleState = "RECOVERY".equals(tokenType)
                ? (user.getStatus() == UserStatus.PENDING_DELETION || user.getStatus() == UserStatus.ACTIVE)
                : user.getStatus() == UserStatus.ACTIVE;

        return ResponseEntity.ok(new TokenActiveResponse(eligibleState));
    }
}
