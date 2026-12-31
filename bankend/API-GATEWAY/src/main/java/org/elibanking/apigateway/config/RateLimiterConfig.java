package org.elibanking.apigateway.config;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import reactor.core.publisher.Mono;

import java.security.Principal;

@Configuration
public class RateLimiterConfig {

    /** Logged-in users are limited per user id; anonymous requests per client IP. */
    @Bean
    @Primary
    public KeyResolver userKeyResolver(ClientIp clientIp) {
        return exchange -> exchange.getPrincipal()
                .map(Principal::getName)
                .map(id -> "user:" + id)
                .switchIfEmpty(Mono.fromSupplier(() -> "ip:" + clientIp.of(exchange.getRequest())));
    }

    /** Auth endpoints (login, register, reset…) are limited per IP to slow down brute force. */
    @Bean
    public KeyResolver ipKeyResolver(ClientIp clientIp) {
        return exchange -> Mono.just("ip:" + clientIp.of(exchange.getRequest()));
    }
}
