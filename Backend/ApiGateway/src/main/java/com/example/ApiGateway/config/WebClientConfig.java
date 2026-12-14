package com.example.ApiGateway.config;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.cloud.client.loadbalancer.reactive.ReactorLoadBalancerExchangeFilterFunction;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Configures reactive {@link WebClient.Builder} for gateway-to-service checks
 * such as token blacklist verification against Auth.
 *
 * <p>Only {@code lb://} URIs are routed through {@link ReactorLoadBalancerExchangeFilterFunction}
 * so direct HTTP/HTTPS URLs (e.g. {@code http://localhost:8081}) are not mistakenly treated
 * as service-discovery hostnames.</p>
 */
@Configuration
public class WebClientConfig {

    @Bean
    @Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
    public WebClient.Builder gatewayWebClientBuilder(
            ObjectProvider<ReactorLoadBalancerExchangeFilterFunction> lbFilterProvider) {
        WebClient.Builder builder = WebClient.builder();
        ReactorLoadBalancerExchangeFilterFunction lbFilter = lbFilterProvider.getIfAvailable();
        if (lbFilter != null) {
            builder.filter(schemeAwareLoadBalancerFilter(lbFilter));
        }
        return builder;
    }

    /**
     * Delegates to Spring Cloud LoadBalancer only when the request URI uses the {@code lb} scheme.
     */
    public static ExchangeFilterFunction schemeAwareLoadBalancerFilter(
            ReactorLoadBalancerExchangeFilterFunction lbFilter) {
        return (request, next) -> {
            String scheme = request.url().getScheme();
            if ("lb".equalsIgnoreCase(scheme)) {
                return lbFilter.filter(request, next);
            }
            return next.exchange(request);
        };
    }
}
