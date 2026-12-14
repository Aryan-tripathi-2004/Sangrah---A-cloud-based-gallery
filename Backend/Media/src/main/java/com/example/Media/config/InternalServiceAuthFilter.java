package com.example.Media.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Rejects direct external requests to internal and downstream API endpoints that lack a valid perimeter token.
 */
@Slf4j
@Component
@RequiredArgsConstructor
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class InternalServiceAuthFilter extends OncePerRequestFilter {

    private final ObjectMapper objectMapper;

    public static final String VALID_INTERNAL_TOKEN_ATTR = "SANGRAH_VALID_INTERNAL_TOKEN";

    private static final Set<String> KNOWN_WEAK_SECRETS = Set.of(
            "sangrah_internal_service_secret_change_in_prod",
            "your-internal-service-secret-change-in-production"
    );

    private static final List<String> PUBLIC_PATH_PREFIXES = List.of(
            "/actuator/health",
            "/actuator/info",
            "/swagger-ui",
            "/v3/api-docs",
            "/api-docs",
            "/error",
            "/api/v1/media/health"
    );

    @Value("${internal.service.header:X-Internal-Service-Token}")
    private String internalTokenHeader;

    @Value("${internal.service.secret:}")
    private String internalServiceSecret;

    @Value("${app.security.strict-secrets:true}")
    private boolean strictSecrets = true;

    @PostConstruct
    void validateSecretConfiguration() {
        if (!strictSecrets) {
            return;
        }
        if (internalServiceSecret == null || internalServiceSecret.isBlank()
                || KNOWN_WEAK_SECRETS.contains(internalServiceSecret.trim())) {
            throw new IllegalStateException("INTERNAL_SERVICE_SECRET must be set to a strong non-default secret in strict mode.");
        }
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {
        String path = canonicalizePath(request.getRequestURI());
        boolean isInternalPath = path != null && (path.startsWith("/internal/") || path.contains("/internal/") || path.endsWith("/internal"));
        boolean validToken = hasValidToken(request.getHeader(internalTokenHeader));

        if (validToken) {
            request.setAttribute(VALID_INTERNAL_TOKEN_ATTR, Boolean.TRUE);
        }

        if (isInternalPath) {
            if (!validToken) {
                log.warn("Blocked unauthorized internal request to {}", path);
                writeForbidden(response, "Missing or invalid internal service token");
                return;
            }
            filterChain.doFilter(request, response);
            return;
        }

        if (!isPublicPath(path) && !validToken) {
            log.warn("Blocked direct bypass request without gateway/internal token to {}", path);
            writeForbidden(response, "Direct unauthenticated service access is prohibited");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String canonicalizePath(String rawUri) {
        if (rawUri == null || rawUri.isBlank()) {
            return "";
        }
        String withoutMatrix = rawUri.replaceAll(";[^/]*", "");
        try {
            String normalized = URI.create(withoutMatrix).normalize().getPath();
            return normalized != null ? normalized : withoutMatrix;
        } catch (IllegalArgumentException ex) {
            return withoutMatrix;
        }
    }

    private boolean isPublicPath(String path) {
        if (path == null) {
            return false;
        }
        return PUBLIC_PATH_PREFIXES.stream()
                .anyMatch(prefix -> path.equals(prefix) || path.equals(prefix + ".html") || path.startsWith(prefix + "/"));
    }

    private boolean hasValidToken(String provided) {
        if (internalServiceSecret == null || internalServiceSecret.isBlank() || provided == null || provided.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                internalServiceSecret.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8));
    }

    private void writeForbidden(HttpServletResponse response, String detail) throws IOException {
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader("X-Content-Type-Options", "nosniff");
        objectMapper.writeValue(response.getOutputStream(), Map.of(
                "type", "https://api.sangrah.com/errors/forbidden",
                "title", "Forbidden",
                "status", HttpStatus.FORBIDDEN.value(),
                "detail", detail
        ));
    }
}
