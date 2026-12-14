package com.example.Auth.application.service.impl;

import com.example.Auth.application.service.interfaces.IJwtService;
import com.example.Auth.shared.enums.Role;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import java.util.UUID;

@Service
public class JwtServiceImpl implements IJwtService {

    private static final Set<String> KNOWN_WEAK_JWT_SECRETS = Set.of(
            "sangrah_secret_key_for_jwt_token_validation_please_change_in_production",
            "your-secret-key-change-in-production"
    );

    private final String rawSecret;
    private final SecretKey secretKey;
    private final long accessTokenExpirySeconds;
    private final long refreshTokenExpirySeconds;
    private final String defaultRole;

    @Value("${app.security.strict-secrets:true}")
    private boolean strictSecrets = true;

    public JwtServiceImpl(@Value("${jwt.secret:}") String secret,
                          @Value("${jwt.access-token-expiration-seconds}") long accessTokenExpirySeconds,
                          @Value("${jwt.refresh-token-expiration-seconds}") long refreshTokenExpirySeconds,
                          @Value("${jwt.default-role}") String defaultRole) {
        this.rawSecret = secret != null ? secret : "";
        this.secretKey = this.rawSecret.isBlank()
                ? null
                : Keys.hmacShaKeyFor(this.rawSecret.getBytes(StandardCharsets.UTF_8));
        this.accessTokenExpirySeconds = accessTokenExpirySeconds;
        this.refreshTokenExpirySeconds = refreshTokenExpirySeconds;
        this.defaultRole = defaultRole;
    }

    @PostConstruct
    void validateJwtSecretConfiguration() {
        if (!strictSecrets) {
            if (secretKey == null) {
                throw new IllegalStateException("JWT_SECRET must be configured before starting Auth service.");
            }
            return;
        }
        String trimmed = rawSecret.trim();
        if (trimmed.length() < 64 || KNOWN_WEAK_JWT_SECRETS.contains(trimmed)) {
            throw new IllegalStateException("JWT_SECRET must be >= 64 characters and non-default in strict mode.");
        }
    }

    @Override
    public String generateAccessToken(String userId, String email, Set<Role> roles, long authVersion) {
        Instant now = Instant.now();
        String resolvedRole = (roles != null && roles.contains(Role.ADMIN))
                ? Role.ADMIN.name()
                : defaultRole;

        return Jwts.builder()
                .subject(userId)
                .claim("email", email)
                .claim("role", resolvedRole)
                .claim("type", "ACCESS")
                .claim("authVersion", authVersion)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(accessTokenExpirySeconds)))
                .signWith(requireSigningKey())
                .compact();
    }

    @Override
    public String generateRecoveryToken(String userId, String email, long authVersion) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(userId)
                .claim("email", email)
                .claim("role", defaultRole)
                .claim("type", "RECOVERY")
                .claim("authVersion", authVersion)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(900)))
                .signWith(requireSigningKey())
                .compact();
    }

    @Override
    public String generateRefreshToken(String userId) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(userId)
                .claim("type", "REFRESH")
                .claim("jti", UUID.randomUUID().toString())  // Unique token ID for blacklist checks
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(refreshTokenExpirySeconds)))
                .signWith(requireSigningKey())
                .compact();
    }

    @Override
    public long getRefreshTokenExpirySeconds() {
        return refreshTokenExpirySeconds;
    }

    @Override
    public String extractUserId(String token) {
        try {
            return Jwts.parser()
                    .verifyWith(requireSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload()
                    .getSubject();
        } catch (ExpiredJwtException e) {
            return e.getClaims() != null ? e.getClaims().getSubject() : null;
        }
    }

    @Override
    public String extractTokenType(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(requireSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return claims.get("type", String.class);
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public Long extractAuthVersion(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(requireSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Object raw = claims.get("authVersion");
            if (raw instanceof Number number) {
                return number.longValue();
            }
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    @Override
    public boolean isTokenValid(String token) {
        try {
            Jwts.parser().verifyWith(requireSigningKey()).build().parseSignedClaims(token);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private SecretKey requireSigningKey() {
        if (secretKey == null) {
            throw new IllegalStateException("JWT signing key is not configured.");
        }
        return secretKey;
    }
}
