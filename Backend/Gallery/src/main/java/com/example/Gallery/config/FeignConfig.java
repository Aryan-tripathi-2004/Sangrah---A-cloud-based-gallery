package com.example.Gallery.config;

import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures outgoing OpenFeign clients to propagate the internal perimeter token.
 */
@Configuration
public class FeignConfig {

    @Bean
    public RequestInterceptor internalServiceTokenInterceptor(
            @Value("${internal.service.header:X-Internal-Service-Token}") String headerName,
            @Value("${internal.service.secret:sangrah_internal_service_secret_change_in_prod}") String secret) {
        return requestTemplate -> {
            if (secret != null && !secret.isBlank()) {
                requestTemplate.header(headerName, secret);
            }
        };
    }
}
