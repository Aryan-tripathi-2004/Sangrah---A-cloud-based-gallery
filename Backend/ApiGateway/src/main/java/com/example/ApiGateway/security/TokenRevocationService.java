package com.example.ApiGateway.security;

import com.example.ApiGateway.config.GatewaySecurityProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Verifies whether an incoming JWT access token has been revoked in Auth's blacklist.
 * Uses a short-TTL bounded in-memory cache keyed by SHA-256 token digest and evicts
 * immediately when logout traffic passes through the gateway.
 */
@Slf4j
@Service
public class TokenRevocationService {

    private static final Duration CACHE_TTL = Duration.ofSeconds(5);
    private static final Duration AUTH_CALL_TIMEOUT = Duration.ofSeconds(2);
    private static final int MAX_CACHE_ENTRIES = 5000;

    private final WebClient webClient;
    private final GatewaySecurityProperties securityProperties;
    private final String authCheckUrl;
    private final String internalTokenHeader;
    private final String internalServiceToken;

    private final Map<String, CachedTokenState> cache = new ConcurrentHashMap<>();
    private final Map<String, Mono<Boolean>> inFlightChecks = new ConcurrentHashMap<>();

    public TokenRevocationService(
            WebClient.Builder webClientBuilder,
            GatewaySecurityProperties securityProperties,
            @Value("${auth.service.url:http://localhost:8081}") String authServiceUrl,
            @Value("${gateway.security.header.internal-token:X-Internal-Service-Token}") String internalTokenHeader,
            @Value("${gateway.security.internal-token:}") String internalServiceToken) {
        this.webClient = webClientBuilder.build();
        this.securityProperties = securityProperties;
        String base = (authServiceUrl != null && !authServiceUrl.isBlank())
                ? authServiceUrl.replaceAll("/+$", "")
                : "http://localhost:8081";
        this.authCheckUrl = base + "/internal/api/v1/auth/token/active";
        this.internalTokenHeader = internalTokenHeader;
        this.internalServiceToken = internalServiceToken;
    }

    public Mono<Boolean> isTokenActive(String token) {
        if (!securityProperties.isBlacklistCheckEnabled()) {
            return Mono.just(true);
        }
        if (token == null || token.isBlank()) {
            return Mono.just(false);
        }

        String digest = sha256Hex(token);
        CachedTokenState cached = cache.get(digest);
        Instant now = Instant.now();
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return Mono.just(cached.active());
        }

        Mono<Boolean> existing = inFlightChecks.get(digest);
        if (existing != null) {
            return existing;
        }

        // Coalesce parallel gateway checks for the same JWT right after login/navigation.
        Mono<Boolean> lookup = fetchTokenActive(digest, token)
                .doFinally(signal -> inFlightChecks.remove(digest))
                .cache();
        Mono<Boolean> raced = inFlightChecks.putIfAbsent(digest, lookup);
        return raced != null ? raced : lookup;
    }

    private Mono<Boolean> fetchTokenActive(String digest, String token) {
        return webClient.get()
                .uri(authCheckUrl)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header(internalTokenHeader, internalServiceToken != null ? internalServiceToken : "")
                .retrieve()
                .bodyToMono(TokenActiveResponse.class)
                .timeout(AUTH_CALL_TIMEOUT)
                .map(resp -> {
                    boolean active = resp != null && resp.active();
                    Instant now = Instant.now();
                    CachedTokenState resolved = cache.compute(digest, (k, existingState) -> {
                        if (existingState != null && !existingState.active() && now.isBefore(existingState.expiresAt())) {
                            return existingState;
                        }
                        if (cache.size() >= MAX_CACHE_ENTRIES && existingState == null) {
                            cache.clear();
                        }
                        return new CachedTokenState(active, now.plus(CACHE_TTL));
                    });
                    return resolved != null && resolved.active();
                })
                .onErrorResume(ex -> {
                    log.warn("Auth token revocation check failed ({}) [{}]: {}",
                            ex.getClass().getSimpleName(), authCheckUrl, ex.getMessage());
                    return Mono.just(securityProperties.isBlacklistFailOpen());
                });
    }

    public void markRevoked(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        String digest = sha256Hex(token);
        inFlightChecks.remove(digest);
        putCache(digest, false, Instant.now().plus(Duration.ofMinutes(15)));
    }

    /**
     * Evicts any cached active status for a token so subsequent requests revalidate live against Auth.
     */
    public void evict(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        String digest = sha256Hex(token);
        inFlightChecks.remove(digest);
        cache.remove(digest);
    }

    private void putCache(String digest, boolean active, Instant expiresAt) {
        if (cache.size() >= MAX_CACHE_ENTRIES) {
            cache.clear();
        }
        cache.put(digest, new CachedTokenState(active, expiresAt));
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private record CachedTokenState(boolean active, Instant expiresAt) {
    }

    public record TokenActiveResponse(boolean active) {
    }
}
