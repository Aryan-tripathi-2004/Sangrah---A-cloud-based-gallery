package com.example.ApiGateway.security;

import com.example.ApiGateway.config.GatewaySecurityProperties;
import com.example.ApiGateway.util.JwtUtil;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import reactor.core.publisher.Mono;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Global authentication, token-revocation, and fail-closed RBAC filter for API Gateway.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthenticationFilter implements GlobalFilter, Ordered {

    private static final String INTERNAL_API_SEGMENT = "/internal/";
    private static final String INTERNAL_API_SUFFIX = "/internal";
    private static final String HEADER_TOKEN_EXPIRED = "Token-Expired";
    private static final String RECOVERY_TOKEN_TYPE = "RECOVERY";
    private static final String LOGOUT_PATH = "/api/v1/auth/logout";
    private static final String CHANGE_PASSWORD_PATH = "/api/v1/users/change-password";
    private static final String USER_PROFILE_PATH = "/api/v1/users/profile";

    private static final Set<String> RESERVED_PROTECTED_EVENT_PREFIXES = Set.of(
            "/api/v1/events/requests",
            "/api/v1/events/deleted"
    );
    private static final Set<String> KNOWN_WEAK_DEFAULTS = Set.of(
            "sangrah_internal_service_secret_change_in_prod",
            "sangrah_secret_key_for_jwt_token_validation_please_change_in_production",
            "your-secret-key-change-in-production",
            "your-internal-service-secret-change-in-production"
    );

    private static final PathPatternParser PATH_PARSER = new PathPatternParser();

    private final JwtUtil jwtUtil;
    private final GatewaySecurityProperties securityProperties;
    private final TokenRevocationService tokenRevocationService;

    @Value("${gateway.security.header.user-id:X-User-Id}")
    private String headerUserId = "X-User-Id";

    @Value("${gateway.security.header.user-email:X-User-Email}")
    private String headerUserEmail = "X-User-Email";

    @Value("${gateway.security.header.user-role:X-User-Role}")
    private String headerUserRole = "X-User-Role";

    @Value("${gateway.security.header.internal-token:X-Internal-Service-Token}")
    private String headerInternalToken = "X-Internal-Service-Token";

    @Value("${gateway.security.internal-token:}")
    private String internalServiceToken;

    @Value("${jwt.secret:}")
    private String jwtSecret;

    @Value("${gateway.security.auth.bearer-prefix:Bearer }")
    private String bearerPrefix = "Bearer ";

    @Value("${gateway.security.auth.token-query-param:token}")
    private String tokenQueryParam = "token";

    @Value("${gateway.security.jwt.expected-type:ACCESS}")
    private String expectedTokenType = "ACCESS";

    @Value("${gateway.security.filter-order:-1}")
    private int filterOrder = -1;

    @PostConstruct
    void validateSecurityConfiguration() {
        Map<String, List<String>> routeRoles = securityProperties.getRouteRoles();
        if (routeRoles != null) {
            for (String key : routeRoles.keySet()) {
                if (key == null || !key.startsWith("/")) {
                    throw new IllegalStateException(
                            "Misconfigured gateway.security.route-roles key '" + key
                                    + "': URL map keys in .properties must be bracketed as [\"/api/...\"] so leading slashes are preserved.");
                }
            }
        }
        if (!securityProperties.isStrictSecrets()) {
            return;
        }
        if (internalServiceToken == null || internalServiceToken.isBlank()
                || KNOWN_WEAK_DEFAULTS.contains(internalServiceToken.trim())) {
            throw new IllegalStateException("INTERNAL_SERVICE_SECRET must be set to a strong non-default secret in strict mode.");
        }
        if (jwtSecret == null || jwtSecret.isBlank()
                || jwtSecret.length() < 64
                || KNOWN_WEAK_DEFAULTS.contains(jwtSecret.trim())) {
            throw new IllegalStateException("JWT_SECRET must be >= 64 chars and non-default in strict mode.");
        }
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        // Strip any client-supplied identity/perimeter headers before any routing decision
        ServerHttpRequest sanitizedRequest = exchange.getRequest().mutate()
                .headers(headers -> {
                    headers.remove(headerUserId);
                    headers.remove(headerUserEmail);
                    headers.remove(headerUserRole);
                    headers.remove(headerInternalToken);
                })
                .build();

        ServerWebExchange sanitizedExchange = exchange.mutate()
                .request(sanitizedRequest)
                .build();

        String path = sanitizedRequest.getPath().toString();
        String rawPath = sanitizedRequest.getURI().getRawPath();

        if (containsInternalSegment(path) || containsInternalSegment(rawPath)) {
            log.warn("Blocked external ingress to internal endpoint: {}", path);
            return Mono.error(new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "External access to internal endpoints is strictly prohibited."));
        }

        if (isOpenApi(path)) {
            return chain.filter(sanitizedExchange);
        }

        String token = extractToken(sanitizedRequest);

        if ((token == null || token.isBlank()) && isAnonymousOpenGetAllowed(sanitizedRequest, path)) {
            ServerHttpRequest.Builder anonBuilder = sanitizedRequest.mutate();
            if (internalServiceToken != null && !internalServiceToken.isBlank()) {
                anonBuilder.header(headerInternalToken, internalServiceToken);
            }
            return chain.filter(sanitizedExchange.mutate().request(anonBuilder.build()).build());
        }

        if (token == null || token.isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Missing authorization token"));
        }

        final Claims claims;
        try {
            claims = jwtUtil.extractAllClaims(token);
        } catch (ExpiredJwtException e) {
            ResponseStatusException exception = new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "The provided authentication token has expired.", e);
            exception.getResponseHeaders().add(HEADER_TOKEN_EXPIRED, "true");
            return Mono.error(exception);
        } catch (JwtException e) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid authentication token.", e));
        }

        String tokenType = jwtUtil.extractTokenType(claims);
        if (RECOVERY_TOKEN_TYPE.equals(tokenType)) {
            if (!isRecoveryPath(path)) {
                return Mono.error(new ResponseStatusException(
                        HttpStatus.FORBIDDEN, "Recovery token may only be used to recover a pending-deletion account."));
            }
        } else if (!expectedTokenType.equals(tokenType)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED, "Invalid token type. Only " + expectedTokenType + " tokens are permitted."));
        }

        String role = jwtUtil.extractRole(claims);
        if (role == null || role.isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.UNAUTHORIZED, "No role claim in token"));
        }

        if ("SYSTEM".equalsIgnoreCase(role) || "INTERNAL".equalsIgnoreCase(role)) {
            return Mono.error(new ResponseStatusException(HttpStatus.FORBIDDEN, "Role not permitted for external requests"));
        }

        if (!RECOVERY_TOKEN_TYPE.equals(tokenType) && !isAuthorized(path, role)) {
            return Mono.error(new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "User with role " + role + " not authorized for path"));
        }

        final String finalToken = token;
        return tokenRevocationService.isTokenActive(finalToken)
                .flatMap(active -> {
                    if (!Boolean.TRUE.equals(active)) {
                        return Mono.error(new ResponseStatusException(
                                HttpStatus.UNAUTHORIZED, "Token has been revoked or is no longer active."));
                    }

                    if (LOGOUT_PATH.equals(path)) {
                        tokenRevocationService.markRevoked(finalToken);
                    } else if (CHANGE_PASSWORD_PATH.equals(path)
                            || (USER_PROFILE_PATH.equals(path) && HttpMethod.DELETE.equals(sanitizedRequest.getMethod()))) {
                        tokenRevocationService.evict(finalToken);
                    }

                    String userId = jwtUtil.extractUserId(claims);
                    String email = jwtUtil.extractEmail(claims);

                    ServerHttpRequest.Builder requestBuilder = sanitizedRequest.mutate()
                            .header(headerUserId, userId != null ? userId : "")
                            .header(headerUserEmail, email != null ? email : "")
                            .header(headerUserRole, role);
                    if (internalServiceToken != null && !internalServiceToken.isBlank()) {
                        requestBuilder.header(headerInternalToken, internalServiceToken);
                    }

                    ServerWebExchange enrichedExchange = sanitizedExchange.mutate()
                            .request(requestBuilder.build())
                            .build();
                    if (CHANGE_PASSWORD_PATH.equals(path)
                            || (USER_PROFILE_PATH.equals(path) && HttpMethod.DELETE.equals(sanitizedRequest.getMethod()))) {
                        return chain.filter(enrichedExchange)
                                .doFinally(signalType -> tokenRevocationService.evict(finalToken));
                    }
                    return chain.filter(enrichedExchange);
                });
    }

    private String extractToken(ServerHttpRequest request) {
        List<String> authHeaders = request.getHeaders().getOrEmpty(HttpHeaders.AUTHORIZATION);
        if (!authHeaders.isEmpty() && authHeaders.get(0).startsWith(bearerPrefix)) {
            return authHeaders.get(0).substring(bearerPrefix.length()).trim();
        }
        String queryToken = request.getQueryParams().getFirst(tokenQueryParam);
        return (queryToken != null && !queryToken.isBlank()) ? queryToken.trim() : null;
    }

    private boolean isOpenApi(String path) {
        List<String> openEndpoints = securityProperties.getOpenEndpoints();
        if (openEndpoints == null || openEndpoints.isEmpty() || path == null) {
            return false;
        }
        for (String endpoint : openEndpoints) {
            if (endpoint == null || endpoint.isBlank()) {
                continue;
            }
            String clean = endpoint.trim().replaceAll("/+$", "");
            if (path.equals(clean) || path.startsWith(clean + "/")) {
                return true;
            }
        }
        return false;
    }

    private boolean isAnonymousOpenGetAllowed(ServerHttpRequest request, String path) {
        HttpMethod method = request.getMethod();
        if (method != HttpMethod.GET && method != HttpMethod.HEAD) {
            return false;
        }
        if (path == null) {
            return false;
        }
        for (String reserved : RESERVED_PROTECTED_EVENT_PREFIXES) {
            if (path.equals(reserved) || path.startsWith(reserved + "/")) {
                return false;
            }
        }
        if ("/api/v1/events".equals(path)) {
            String scope = request.getQueryParams().getFirst("scope");
            if (scope != null && !scope.isBlank() && !"GLOBAL".equalsIgnoreCase(scope.trim())) {
                return false;
            }
        }
        return matchesAnyPattern(path, securityProperties.getOpenGetEndpoints());
    }

    private boolean isRecoveryPath(String path) {
        return matchesAnyPattern(path, securityProperties.getRecoveryEndpoints());
    }

    private boolean matchesAnyPattern(String path, List<String> patterns) {
        if (path == null || patterns == null || patterns.isEmpty()) {
            return false;
        }
        PathContainer container = PathContainer.parsePath(path);
        for (String rawPattern : patterns) {
            if (rawPattern == null || rawPattern.isBlank()) {
                continue;
            }
            PathPattern compiled = PATH_PARSER.parse(rawPattern.trim());
            if (compiled.matches(container)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Fail-closed RBAC evaluation against {@link GatewaySecurityProperties#getRouteRoles()}.
     */
    private boolean isAuthorized(String path, String role) {
        Map<String, List<String>> routeRoles = securityProperties.getRouteRoles();
        if (routeRoles == null || routeRoles.isEmpty() || path == null) {
            return false;
        }

        List<Map.Entry<String, List<String>>> sortedRoutes = routeRoles.entrySet().stream()
                .filter(e -> e.getKey() != null && !e.getKey().isBlank())
                .sorted((a, b) -> Integer.compare(b.getKey().trim().length(), a.getKey().trim().length()))
                .toList();

        for (Map.Entry<String, List<String>> entry : sortedRoutes) {
            String cleanRoute = entry.getKey().trim().replaceAll("/+$", "");
            if (path.equals(cleanRoute) || path.startsWith(cleanRoute + "/")) {
                List<String> allowedRoles = entry.getValue();
                if (allowedRoles == null || allowedRoles.isEmpty()) {
                    return false;
                }
                String normalizedRole = role.trim().toUpperCase(Locale.ROOT);
                if (normalizedRole.startsWith("ROLE_")) {
                    normalizedRole = normalizedRole.substring("ROLE_".length());
                }
                return allowedRoles.contains(normalizedRole) || allowedRoles.contains("ROLE_" + normalizedRole);
            }
        }
        return false;
    }

    private boolean containsInternalSegment(String candidatePath) {
        if (candidatePath == null || candidatePath.isBlank()) {
            return false;
        }
        String lower = candidatePath.toLowerCase(Locale.ROOT);
        return lower.contains(INTERNAL_API_SEGMENT) || lower.endsWith(INTERNAL_API_SUFFIX);
    }

    @Override
    public int getOrder() {
        return filterOrder;
    }
}
