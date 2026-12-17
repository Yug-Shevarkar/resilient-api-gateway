package com.yug.gateway.filter;

import java.util.Map;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import com.yug.gateway.security.AuthenticationGlobalFilter;
import com.yug.gateway.security.ErrorResponses;

import reactor.core.publisher.Mono;

@Component
public class RateLimitGlobalFilter implements GlobalFilter, Ordered {

    private final TokenBucketRateLimiter limiter;

    public RateLimitGlobalFilter(TokenBucketRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    public int getOrder() {
        return -100;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        if (route == null) {
            return chain.filter(exchange);
        }

        Map<String, Object> metadata = route.getMetadata();
        Object clientId = metadata.get("clientId");
        if (!(metadata.get("rateLimitCapacity") instanceof Number capacityValue)
                || !(metadata.get("rateLimitRefillPerSec") instanceof Number refillValue)
                || clientId == null) {
            return chain.filter(exchange);
        }

        int capacity = capacityValue.intValue();
        int refillPerSec = refillValue.intValue();
        String callerId = exchange.getAttributeOrDefault(AuthenticationGlobalFilter.CALLER_ATTR, "unknown");
        String key = "rl:" + clientId + ":" + callerId;

        return limiter.tryAcquire(key, capacity, refillPerSec).flatMap(result -> {
            exchange.getResponse().getHeaders().set("X-RateLimit-Limit", String.valueOf(capacity));
            exchange.getResponse().getHeaders().set("X-RateLimit-Remaining", String.valueOf(result.remaining()));
            if (result.allowed()) {
                return chain.filter(exchange);
            }
            long retryAfterSec = Math.max(1, (result.retryAfterMs() + 999) / 1000);
            return ErrorResponses.write(exchange, HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded",
                    Map.of("Retry-After", String.valueOf(retryAfterSec)));
        });
    }
}
