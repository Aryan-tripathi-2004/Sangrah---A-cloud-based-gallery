package com.example.ApiGateway;

import com.example.ApiGateway.config.GatewaySecurityProperties;
import com.example.ApiGateway.security.AuthenticationFilter;
import com.example.ApiGateway.security.TokenRevocationService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@SpringBootTest
class ApiGatewayApplicationTests {

    @Autowired
    private GatewaySecurityProperties securityProperties;

    @Autowired
    private AuthenticationFilter authenticationFilter;

    @Value("${jwt.secret}")
    private String jwtSecret;

    @MockitoBean
    private TokenRevocationService tokenRevocationService;

    @Test
    void contextLoadsAndBindsRouteRolePrefixesWithLeadingSlashes() {
        Map<String, List<String>> routeRoles = securityProperties.getRouteRoles();
        assertNotNull(routeRoles);
        assertFalse(routeRoles.isEmpty());

        List<String> expectedUserPaths = List.of(
                "/api/v1/auth",
                "/api/v1/users",
                "/api/v1/gallery",
                "/api/v1/media",
                "/api/v1/events",
                "/api/v1/billing",
                "/api/v1/notifications"
        );
        for (String path : expectedUserPaths) {
            assertTrue(routeRoles.containsKey(path), "Expected route-roles key: " + path + ", actual keys: " + routeRoles.keySet());
            assertTrue(routeRoles.get(path).contains("USER"), "Expected USER role allowed on: " + path);
        }

        assertEquals(List.of("ADMIN"), routeRoles.get("/api/v1/billing/jobs"));
        assertEquals(List.of("ADMIN"), routeRoles.get("/api/v1/admin/"));
    }

    @Test
    void authenticatedUserAccessesCoreModulesWhileAdminRoutesStayRestricted() {
        when(tokenRevocationService.isTokenActive(anyString())).thenReturn(Mono.just(true));
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(any())).thenReturn(Mono.empty());

        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        Instant now = Instant.now();
        String userJwt = Jwts.builder()
                .subject("user-123")
                .claim("email", "user@sangrah.app")
                .claim("role", "USER")
                .claim("type", "ACCESS")
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(300)))
                .signWith(key)
                .compact();

        for (String endpoint : List.of(
                "/api/v1/users/profile",
                "/api/v1/events",
                "/api/v1/gallery/counts",
                "/api/v1/billing/dashboard/comprehensive",
                "/api/v1/notifications/counts",
                "/api/v1/media/quota")) {
            MockServerHttpRequest req = MockServerHttpRequest.get(endpoint)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                    .build();
            assertDoesNotThrow(() -> authenticationFilter.filter(MockServerWebExchange.from(req), chain).block(),
                    "USER role should be authorized for " + endpoint);
        }

        MockServerHttpRequest adminOnlyReq = MockServerHttpRequest.post("/api/v1/billing/jobs/monthly-invoices")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + userJwt)
                .build();
        ResponseStatusException forbidden = assertThrows(ResponseStatusException.class,
                () -> authenticationFilter.filter(MockServerWebExchange.from(adminOnlyReq), chain).block());
        assertEquals(HttpStatus.FORBIDDEN, forbidden.getStatusCode());
    }
}
