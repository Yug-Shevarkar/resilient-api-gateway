package com.yug.gateway.observability;

import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.route.Route;
import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;

import com.yug.gateway.exception.ErrorWriter;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;

/**
 * Outermost filter. Gives every request an id (X-Request-Id), forwards it upstream,
 * records Micrometer metrics and writes one JSON access-log line per request.
 */
@Component
public class RequestObservabilityFilter implements WebFilter, Ordered {

    public static final String REQUEST_ID_ATTR = "gateway.request.id";
    public static final String HEADER = "X-Request-Id";

    private static final Logger access = LoggerFactory.getLogger("access");
    private static final Logger log = LoggerFactory.getLogger(RequestObservabilityFilter.class);
    private static final Pattern VALID_ID = Pattern.compile("^[A-Za-z0-9._-]{8,64}$");
    private static final Set<String> KNOWN_METHODS =
            Set.of("GET", "POST", "PUT", "PATCH", "DELETE", "HEAD", "OPTIONS");

    private final MeterRegistry meterRegistry;
    private final boolean accessLogEnabled;

    public RequestObservabilityFilter(MeterRegistry meterRegistry,
                                      @Value("${gateway.access-log.enabled:true}") boolean accessLogEnabled) {
        this.meterRegistry = meterRegistry;
        this.accessLogEnabled = accessLogEnabled;
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
        long start = System.nanoTime();
        String incoming = exchange.getRequest().getHeaders().getFirst(HEADER);
        String requestId = incoming != null && VALID_ID.matcher(incoming).matches()
                ? incoming : UUID.randomUUID().toString();

        exchange.getAttributes().put(REQUEST_ID_ATTR, requestId);
        exchange.getResponse().beforeCommit(() -> {
            exchange.getResponse().getHeaders().set(HEADER, requestId);
            return Mono.empty();
        });

        ServerHttpRequest request = exchange.getRequest().mutate().header(HEADER, requestId).build();
        ServerWebExchange mutated = exchange.mutate().request(request).build();

        AtomicReference<Throwable> failure = new AtomicReference<>();
        return chain.filter(mutated)
                .doOnError(failure::set)
                .doFinally(signal -> record(mutated, requestId, start, signal, failure.get()));
    }

    private void record(ServerWebExchange exchange, String requestId, long startNanos,
                        SignalType signal, Throwable error) {
        try {
            long elapsed = System.nanoTime() - startNanos;
            int status = resolveStatus(exchange, signal, error);

            Route route = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ROUTE_ATTR);
            String clientId = "none";
            if (route != null && route.getMetadata().get("clientId") != null) {
                clientId = String.valueOf(route.getMetadata().get("clientId"));
            }

            HttpHeaders headers = exchange.getResponse().getHeaders();
            String cache = headers.getFirst("X-Cache") != null ? headers.getFirst("X-Cache") : "NONE";
            boolean fallback = "true".equals(headers.getFirst("X-Fallback"));
            String rawMethod = exchange.getRequest().getMethod().name();
            String method = KNOWN_METHODS.contains(rawMethod) ? rawMethod : "OTHER";

            Timer.builder("gateway.requests")
                    .description("Requests handled by the gateway")
                    .tag("clientId", clientId)
                    .tag("method", method)
                    .tag("status", String.valueOf(status))
                    .tag("cache", cache)
                    .tag("fallback", String.valueOf(fallback))
                    .publishPercentileHistogram()
                    .minimumExpectedValue(Duration.ofMillis(5))
                    .maximumExpectedValue(Duration.ofSeconds(30))
                    .register(meterRegistry)
                    .record(elapsed, TimeUnit.NANOSECONDS);

            if (accessLogEnabled) {
                String path = exchange.getRequest().getPath().value();
                if (path.length() > 200) {
                    path = path.substring(0, 200);
                }
                access.info("{\"ts\":\"" + Instant.now() + "\",\"requestId\":\"" + ErrorWriter.escape(requestId)
                        + "\",\"method\":\"" + method + "\",\"path\":\"" + ErrorWriter.escape(path)
                        + "\",\"status\":" + status + ",\"durationMs\":" + (elapsed / 1_000_000)
                        + ",\"clientId\":\"" + ErrorWriter.escape(clientId)
                        + "\",\"cache\":\"" + cache + "\"}");
            }
        } catch (RuntimeException e) {
            log.warn("Could not record request metrics: {}", e.toString());
        }
    }

    private int resolveStatus(ServerWebExchange exchange, SignalType signal, Throwable error) {
        if (error != null) {
            return error instanceof ResponseStatusException rse ? rse.getStatusCode().value() : 500;
        }
        if (signal == SignalType.CANCEL) {
            return 499;
        }
        return exchange.getResponse().getStatusCode() != null ? exchange.getResponse().getStatusCode().value() : 200;
    }
}