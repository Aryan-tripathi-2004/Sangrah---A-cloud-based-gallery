package com.example.Auth.application.service.interfaces;

import com.example.Auth.shared.enums.Role;
import java.util.Set;

public interface IJwtService {
    String generateAccessToken(String userId, String email, Set<Role> roles, long authVersion);
    String generateRecoveryToken(String userId, String email, long authVersion);
    String generateRefreshToken(String userId);
    long getRefreshTokenExpirySeconds();
    String extractUserId(String token);
    String extractTokenType(String token);
    Long extractAuthVersion(String token);
    boolean isTokenValid(String token);
}
