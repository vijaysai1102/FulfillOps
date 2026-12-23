package com.fulfillops.gateway;

import java.net.InetSocketAddress;
import java.security.Principal;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.filter.ratelimit.RedisRateLimiter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** Limits signed-in callers by user and sign-in attempts by address. Fails open when Redis is down. */
@Component
public class RateLimitFilter implements GlobalFilter, Ordered {

    private static final String AUTH_PATH = "/api/v1/auth/";

    private final RedisRateLimiter apiLimiter;
    private final RedisRateLimiter authLimiter;

    public RateLimitFilter(@Qualifier("apiRateLimiter") RedisRateLimiter apiLimiter,
                           @Qualifier("authRateLimiter") RedisRateLimiter authLimiter) {
        this.apiLimiter = apiLimiter;
        this.authLimiter = authLimiter;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        boolean authenticating = exchange.getRequest().getPath().value().startsWith(AUTH_PATH);
        Mono<String> callerKey = authenticating ? Mono.just("auth:" + clientAddress(exchange))
                : exchange.getPrincipal().map(Principal::getName).map(name -> "user:" + name)
                        .defaultIfEmpty("address:" + clientAddress(exchange));
        RedisRateLimiter limiter = authenticating ? authLimiter : apiLimiter;
        return callerKey.flatMap(key -> limiter.isAllowed("gateway", key)).flatMap(decision -> decision.isAllowed()
                ? chain.filter(exchange)
                : Mono.error(new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS)));
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static String clientAddress(ServerWebExchange exchange) {
        InetSocketAddress address = exchange.getRequest().getRemoteAddress();
        return address == null || address.getAddress() == null ? "unknown" : address.getAddress().getHostAddress();
    }

    @Configuration
    static class LimiterConfiguration {

        @Bean
        @Primary
        RedisRateLimiter apiRateLimiter(GatewayProperties properties) {
            return new RedisRateLimiter(properties.rateLimit().requestsPerSecond(), properties.rateLimit().burst());
        }

        @Bean
        RedisRateLimiter authRateLimiter(GatewayProperties properties) {
            return new RedisRateLimiter(properties.rateLimit().authRequestsPerSecond(),
                    properties.rateLimit().authBurst());
        }
    }
}
