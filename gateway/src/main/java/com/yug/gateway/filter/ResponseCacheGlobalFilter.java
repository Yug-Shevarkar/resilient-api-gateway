package com.yug.gateway.filter;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import org.reactivestreams.Publisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.core.io.buffer.DataBufferFactory;
import org.springframework.core.io.buffer.DataBufferUtils;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.http.server.reactive.ServerHttpResponseDecorator;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;

import com.yug.gateway.security.AuthenticationGlobalFilter;

import reactor.core.publisher.Mono;

/**
 * Redis response cache for GET requests of clients with cacheTtlSeconds > 0.
 * Caches only 200 responses with a UTF-8 JSON or text body up to 256 KB.
 */
@Component
public class ResponseCacheGlobalFilter implements GlobalFilter, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ResponseCacheGlobalFilter.class);
    private static final int MAX_CACHEABLE_BYTES = 256 * 1024;

    private final ReactiveStringRedisTemplate redis;

    public ResponseCacheGlobalFilter(ReactiveStringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public int getOrder() {
        return -50;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
        if (route == null || exchange.getRequest().getMethod() != HttpMethod.GET) {
            return chain.filter(exchange);
        }
        Map<String, Object> metadata = route.getMetadata();
        int ttlSeconds = metadata.get("cacheTtlSeconds") instanceof Number n ? n.intValue() : 0;
        if (ttlSeconds <= 0) {
            return chain.filter(exchange);
        }

        String requestCacheControl = exchange.getRequest().getHeaders().getCacheControl();
        if (requestCacheControl != null && requestCacheControl.toLowerCase(Locale.ROOT).contains("no-cache")) {
            exchange.getResponse().getHeaders().set("X-Cache", "BYPASS");
            return chain.filter(exchange);
        }

        String key = cacheKey(exchange, metadata);

        return redis.<String, String>opsForHash().entries(key)
                .collectMap(Map.Entry::getKey, Map.Entry::getValue)
                .onErrorResume(ex -> {
                    log.warn("Cache read failed, bypassing cache: {}", ex.toString());
                    return Mono.just(Map.<String, String>of());
                })
                .flatMap(cached -> cached.containsKey("body")
                        ? serveFromCache(exchange, cached)
                        : fetchAndStore(exchange, chain, key, ttlSeconds));
    }

    private Mono<Void> serveFromCache(ServerWebExchange exchange, Map<String, String> cached) {
        byte[] bytes = cached.get("body").getBytes(StandardCharsets.UTF_8);
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.OK);
        String contentType = cached.get("contentType");
        if (contentType != null && !contentType.isEmpty()) {
            response.getHeaders().set(HttpHeaders.CONTENT_TYPE, contentType);
        }
        response.getHeaders().set("X-Cache", "HIT");
        response.getHeaders().setContentLength(bytes.length);
        return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
    }

    private Mono<Void> fetchAndStore(ServerWebExchange exchange, GatewayFilterChain chain, String key,
                                     int ttlSeconds) {
        ServerHttpResponse original = exchange.getResponse();
        original.getHeaders().set("X-Cache", "MISS");
        DataBufferFactory bufferFactory = original.bufferFactory();

        ServerHttpResponseDecorator decorated = new ServerHttpResponseDecorator(original) {
            @Override
            public Mono<Void> writeWith(Publisher<? extends DataBuffer> body) {
                MediaType contentType = getHeaders().getContentType();
                boolean ok = getStatusCode() != null && getStatusCode().value() == 200;
                if (!ok || !isCacheable(contentType) || getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING)!=null) {
                    return super.writeWith(body);
                }
                return DataBufferUtils.join(body)
                        .map(Optional::of)
                        .defaultIfEmpty(Optional.empty())
                        .flatMap(joined -> {
                            if (joined.isEmpty()) {
                                return super.writeWith(Mono.empty());
                            }
                            DataBuffer buffer = joined.get();
                            byte[] bytes = new byte[buffer.readableByteCount()];
                            buffer.read(bytes);
                            DataBufferUtils.release(buffer);
                            Mono<Void> store = bytes.length <= MAX_CACHEABLE_BYTES
                                    ? store(key, ttlSeconds, contentType.toString(), bytes)
                                    : Mono.empty();
                            return store.then(super.writeWith(Mono.just(bufferFactory.wrap(bytes))));
                        });
            }
        };
        return chain.filter(exchange.mutate()
                .request(r-> r.headers(h -> h.remove(HttpHeaders.ACCEPT_ENCODING)))
                .response(decorated)
                .build());
    }

    private boolean isCacheable(MediaType type) {
        if (type == null) {
            return false;
        }
        boolean textual = type.isCompatibleWith(MediaType.APPLICATION_JSON) || "text".equals(type.getType());
        boolean utf8 = type.getCharset() == null || StandardCharsets.UTF_8.equals(type.getCharset());
        return textual && utf8;
    }

    private Mono<Void> store(String key, int ttlSeconds, String contentType, byte[] bytes) {
        Map<String, String> entry = Map.of(
                "contentType", contentType,
                "body", new String(bytes, StandardCharsets.UTF_8));
        return redis.<String, String>opsForHash().putAll(key, entry)
                .then(redis.expire(key, Duration.ofSeconds(ttlSeconds)))
                .then()
                .onErrorResume(ex -> {
                    log.warn("Cache write failed: {}", ex.toString());
                    return Mono.empty();
                });
    }

    private String cacheKey(ServerWebExchange exchange, Map<String, Object> metadata) {
        Object clientId = metadata.get("clientId");
        Object version = metadata.getOrDefault("cacheVersion", 0L);
        String authType = String.valueOf(metadata.getOrDefault("authType", "NONE"));
        // Authenticated clients get one cache entry per caller, so one caller's data is never served to another.
        String caller = "NONE".equals(authType)
                ? "-"
                : exchange.getAttributeOrDefault(AuthenticationGlobalFilter.CALLER_ATTR, "unknown");
        URI uri = exchange.getRequest().getURI();
        String path = uri.getRawPath() + (uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "");
        return "cache:" + clientId + ":" + version + ":" + sha256(caller + "|" + path);
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
