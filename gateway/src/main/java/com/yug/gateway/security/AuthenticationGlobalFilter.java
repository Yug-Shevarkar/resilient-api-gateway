package com.yug.gateway.security;

import java.net.InetSocketAddress;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

@Component
public class AuthenticationGlobalFilter implements GlobalFilter, Ordered {

    public static final String CALLER_ATTR = "gateway.caller.id";

    private final ApiKeyService apiKeyService;
    private final ReactiveJwtDecoder jwtDecoder;

    public AuthenticationGlobalFilter(ApiKeyService apiKeyService, ReactiveJwtDecoder jwtDecoder) {
        this.apiKeyService = apiKeyService;
        this.jwtDecoder = jwtDecoder;
    }

    @Override
    public int getOrder() {
        return -200;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        if (route == null) {
            return chain.filter(exchange);
        }

        Map<String, Object> metadata = route.getMetadata();
        String authType = String.valueOf(metadata.getOrDefault("authType", "NONE"));
        Long clientId = metadata.get("clientId") instanceof Number n ? n.longValue() : null;

        return switch (authType) {
            case "API_KEY" -> authenticateApiKey(exchange, chain, clientId);
            case "JWT" -> authenticateJwt(exchange, chain);
            default -> proceed(exchange, chain, "ip:" + remoteIp(exchange));
        };
    }

    private Mono<Void> authenticateApiKey(ServerWebExchange exchange, GatewayFilterChain chain, Long clientId) {
        String key = exchange.getRequest().getHeaders().getFirst("X-API-Key");
        if (key == null || key.isBlank()) {
            return ErrorResponses.write(exchange, HttpStatus.UNAUTHORIZED, "Missing X-API-Key header");
        }
        return apiKeyService.findActive(key)
                .map(Optional::of)
                .defaultIfEmpty(Optional.empty())
                .flatMap(found -> {
                    if (found.isEmpty()) {
                        return ErrorResponses.write(exchange, HttpStatus.UNAUTHORIZED, "Invalid or revoked API key");
                    }
                    ApiKey apiKey = found.get();
                    if (!Objects.equals(apiKey.getClientId(), clientId)) {
                        return ErrorResponses.write(exchange, HttpStatus.FORBIDDEN,
                                "This API key is not valid for this service");
                    }
                    return proceed(exchange, chain, "key:" + apiKey.getId());
                });
    }

    private Mono<Void> authenticateJwt(ServerWebExchange exchange, GatewayFilterChain chain) {
        String header = exchange.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return ErrorResponses.write(exchange, HttpStatus.UNAUTHORIZED, "Missing Bearer token");
        }
        String token = header.substring(7).trim();
        return jwtDecoder.decode(token)
                .map(jwt -> Optional.of(jwt.getSubject() != null ? jwt.getSubject() : "unknown"))
                .onErrorResume(ex -> Mono.just(Optional.<String>empty()))
                .flatMap(caller -> caller.isPresent()
                        ? proceed(exchange, chain, "sub:" + caller.get())
                        : ErrorResponses.write(exchange, HttpStatus.UNAUTHORIZED, "Invalid or expired token"));
    }

    private Mono<Void> proceed(ServerWebExchange exchange, GatewayFilterChain chain, String callerId) {
        exchange.getAttributes().put(CALLER_ATTR, callerId);
        return chain.filter(exchange);
    }

    private String remoteIp(ServerWebExchange exchange) {
        InetSocketAddress address = exchange.getRequest().getRemoteAddress();
        return address != null && address.getAddress() != null
                ? address.getAddress().getHostAddress()
                : "unknown";
    }
}