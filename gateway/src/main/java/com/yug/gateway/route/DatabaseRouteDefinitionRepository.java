package com.yug.gateway.route;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.cloud.gateway.filter.FilterDefinition;
import org.springframework.cloud.gateway.handler.predicate.PredicateDefinition;
import org.springframework.cloud.gateway.route.RouteDefinition;
import org.springframework.cloud.gateway.route.RouteDefinitionRepository;
import org.springframework.stereotype.Component;

import com.yug.gateway.client.Client;
import com.yug.gateway.client.ClientRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
public class DatabaseRouteDefinitionRepository implements RouteDefinitionRepository {

    private final ClientRepository clientRepository;

    public DatabaseRouteDefinitionRepository(ClientRepository clientRepository) {
        this.clientRepository = clientRepository;
    }

    @Override
    public Flux<RouteDefinition> getRouteDefinitions() {
        return clientRepository.findByEnabledTrue().map(this::toRouteDefinition);
    }

    @Override
    public Mono<Void> save(Mono<RouteDefinition> route) {
        return Mono.error(new UnsupportedOperationException("Routes are managed through /admin/clients"));
    }

    @Override
    public Mono<Void> delete(Mono<String> routeId) {
        return Mono.error(new UnsupportedOperationException("Routes are managed through /admin/clients"));
    }

    private RouteDefinition toRouteDefinition(Client client) {
        RouteDefinition definition = new RouteDefinition();
        definition.setId("client-" + client.getId());
        definition.setUri(URI.create(client.getBaseUrl()));
        definition.setPredicates(List.of(new PredicateDefinition("Path=" + client.getPathPrefix() + "/**")));

        // Order matters: the first filter is the outermost one.
        // StripPrefix -> CircuitBreaker (outer) -> Retry (inner) -> downstream call
        List<FilterDefinition> filters = new ArrayList<>();
        filters.add(new FilterDefinition("StripPrefix=" + segmentCount(client.getPathPrefix())));
        if (client.isCircuitBreakerEnabled()) {
            filters.add(circuitBreakerFilter(client));
        }
        if (client.getRetryAttempts() > 0) {
            filters.add(retryFilter(client));
        }
        definition.setFilters(filters);

        Map<String, Object> metadata = new HashMap<>();
        metadata.put("response-timeout", client.getTimeoutMs());
        metadata.put("connect-timeout", 2000);
        metadata.put("clientId", client.getId());
        metadata.put("authType", client.getAuthType());
        metadata.put("rateLimitCapacity", client.getRateLimitCapacity());
        metadata.put("rateLimitRefillPerSec", client.getRateLimitRefillPerSec());
        definition.setMetadata(metadata);
        return definition;
    }

    private FilterDefinition circuitBreakerFilter(Client client) {
        Map<String, String> args = new LinkedHashMap<>();
        args.put("name", "client-" + client.getId());
        args.put("fallbackUri", "forward:/fallback/" + client.getId());
        args.put("statusCodes", "500,502,503,504");
        FilterDefinition filter = new FilterDefinition();
        filter.setName("CircuitBreaker");
        filter.setArgs(args);
        return filter;
    }

    private FilterDefinition retryFilter(Client client) {
        Map<String, String> args = new LinkedHashMap<>();
        args.put("retries", String.valueOf(client.getRetryAttempts()));
        args.put("methods", "GET");
        args.put("statuses", "INTERNAL_SERVER_ERROR,BAD_GATEWAY,GATEWAY_TIMEOUT");
        args.put("backoff.firstBackoff", "100ms");
        args.put("backoff.maxBackoff", "1000ms");
        args.put("backoff.factor", "2");
        args.put("backoff.basedOnPreviousValue", "false");
        FilterDefinition filter = new FilterDefinition();
        filter.setName("Retry");
        filter.setArgs(args);
        return filter;
    }

    private int segmentCount(String prefix) {
        return (int) prefix.chars().filter(ch -> ch == '/').count();
    }
}