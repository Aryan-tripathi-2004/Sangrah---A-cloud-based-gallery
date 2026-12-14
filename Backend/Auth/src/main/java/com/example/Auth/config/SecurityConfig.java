package com.example.Auth.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private static final Set<String> KNOWN_WEAK_INTERNAL_SECRETS = Set.of(
            "sangrah_internal_service_secret_change_in_prod",
            "your-internal-service-secret-change-in-production"
    );

    private final ObjectMapper objectMapper;

    @Value("${security.header.user-id:X-User-Id}")
    private String userIdHeader;

    @Value("${internal.service.header:X-Internal-Service-Token}")
    private String internalTokenHeader;

    @Value("${internal.service.secret:}")
    private String internalServiceSecret;

    @Value("${app.security.strict-secrets:true}")
    private boolean strictSecrets = true;

    @PostConstruct
    void validateInternalSecretConfiguration() {
        if (!strictSecrets) {
            return;
        }
        if (internalServiceSecret == null || internalServiceSecret.isBlank()
                || KNOWN_WEAK_INTERNAL_SECRETS.contains(internalServiceSecret.trim())) {
            throw new IllegalStateException(
                    "INTERNAL_SERVICE_SECRET must be set to a strong non-default secret in strict mode.");
        }
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .addFilterBefore(gatewayHeaderAuthenticationFilter(), UsernamePasswordAuthenticationFilter.class)
            .authorizeHttpRequests(authz -> authz
                // Public endpoints - no authentication required
                .requestMatchers("/api/v1/auth/register").permitAll()
                .requestMatchers("/api/v1/auth/login").permitAll()
                .requestMatchers("/api/v1/auth/token/refresh").permitAll()
                .requestMatchers("/api/v1/auth/token/validate").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/users/availability", "/api/v1/users/public/**").permitAll()
                .requestMatchers("/internal/**").hasRole("INTERNAL")

                // Actuator and Swagger endpoints
                .requestMatchers("/actuator/health/**").permitAll()
                .requestMatchers("/swagger-ui/**").permitAll()
                .requestMatchers("/v3/api-docs/**").permitAll()
                .requestMatchers("/api-docs").permitAll()

                // All other endpoints require authentication (including logout & recovery via Gateway)
                .anyRequest().authenticated()
            )
            .httpBasic(AbstractHttpConfigurer::disable)
            .formLogin(AbstractHttpConfigurer::disable)
            .logout(AbstractHttpConfigurer::disable);

        return http.build();
    }

    private OncePerRequestFilter gatewayHeaderAuthenticationFilter() {
        return new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(
                    @NonNull HttpServletRequest request,
                    @NonNull HttpServletResponse response,
                    @NonNull FilterChain filterChain) throws ServletException, IOException {
                String path = request.getRequestURI();
                boolean validInternalToken = hasValidInternalToken(request.getHeader(internalTokenHeader));

                if (path != null && (path.startsWith("/internal/") || path.contains("/internal/"))) {
                    if (!validInternalToken) {
                        rejectForbidden(response, "Valid internal service token is required");
                        return;
                    }
                    var internalAuth = new UsernamePasswordAuthenticationToken(
                            "internal-service", null, List.of(new SimpleGrantedAuthority("ROLE_INTERNAL")));
                    SecurityContextHolder.getContext().setAuthentication(internalAuth);
                    filterChain.doFilter(request, response);
                    return;
                }

                String userId = request.getHeader(userIdHeader);
                String role = request.getHeader("X-User-Role");
                if (userId != null && !userId.isBlank()
                        && validInternalToken
                        && SecurityContextHolder.getContext().getAuthentication() == null) {
                    String normalizedRole = (role != null && !role.isBlank()) ? role.trim().toUpperCase() : "USER";
                    if ("SYSTEM".equals(normalizedRole) || "INTERNAL".equals(normalizedRole)) {
                        rejectForbidden(response, "Invalid role for external user route");
                        return;
                    }
                    String resolvedRole = normalizedRole.startsWith("ROLE_") ? normalizedRole : "ROLE_" + normalizedRole;
                    var auth = new UsernamePasswordAuthenticationToken(
                            userId, null, List.of(new SimpleGrantedAuthority(resolvedRole)));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
                filterChain.doFilter(request, response);
            }
        };
    }

    private boolean hasValidInternalToken(String providedToken) {
        if (internalServiceSecret == null || internalServiceSecret.isBlank()
                || providedToken == null || providedToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                internalServiceSecret.getBytes(StandardCharsets.UTF_8),
                providedToken.getBytes(StandardCharsets.UTF_8));
    }

    private void rejectForbidden(HttpServletResponse response, String detail) throws IOException {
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
