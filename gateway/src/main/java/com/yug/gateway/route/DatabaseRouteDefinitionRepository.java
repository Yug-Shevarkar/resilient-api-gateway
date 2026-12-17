package com.yug.gateway.route;

import java.net.URI;
import java.time.ZoneOffset;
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
import com.yug.gateway.client.HeaderRule;
import com.yug.gateway.client.HeaderRuleRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Component
public class DatabaseRouteDefinitionRepository implements RouteDefinitionRepository {

    private final ClientRepository clientRepository;
    private final HeaderRuleRepository headerRuleRepository;

    public DatabaseRouteDefinitionRepository(ClientRepository clientRepository,
                                             HeaderRuleRepository headerRuleRepository) {
        this.clientRepository = clientRepository;
        this.headerRuleRepository = headerRuleRepository;
    }

    @Override
    public Flux<RouteDefinition> getRouteDefinitions() {
        return clientRepository.findByEnabledTrue()
                .concatMap(client -> headerRuleRepository.findByClientId(client.getId())
                        .collectList()
                        .map(rules -> toRouteDefinition(client, rules)));
    }

    @Override
    public Mono<Void> save(Mono<RouteDefinition> route) {
        return Mono.error(new UnsupportedOperationException("Routes are managed through /admin/clients"));
    }

    @Override
    public Mono<Void> delete(Mono<String> routeId) {
        return Mono.error(new UnsupportedOperationException("Routes are managed through /admin/clients"));
    }

    private RouteDefinition toRouteDefinition(Client client, List<HeaderRule> rules) {
        RouteDefinition definition = new RouteDefinition();
        definition.setId("client-" + client.getId());
        definition.setUri(URI.create(client.getBaseUrl()));
        definition.setPredicates(List.of(new PredicateDefinition("Path=" + client.getPathPrefix() + "/**")));

        // First filter = outermost. Request transforms run first, then circuit breaker, then retry.
        List<FilterDefinition> filters = new ArrayList<>();
        filters.add(new FilterDefinition("StripPrefix=" + segmentCount(client.getPathPrefix())));
        if (client.getUpstreamPathPrefix() != null) {
            filters.add(filter("PrefixPath", Map.of("prefix", client.getUpstreamPathPrefix())));
        }
        for (HeaderRule rule : rules) {
            filters.add(headerFilter(rule));
        }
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
        metadata.put("cacheTtlSeconds", client.getCacheTtlSeconds());
        metadata.put("cacheVersion", client.getUpdatedAt() != null
                ? client.getUpdatedAt().toInstant(ZoneOffset.UTC).toEpochMilli() : 0L);
        definition.setMetadata(metadata);
        return definition;
    }

    private FilterDefinition headerFilter(HeaderRule rule) {
        boolean request = "REQUEST".equals(rule.getDirection());
        boolean set = "SET".equals(rule.getAction());
        String filterName = (set ? "Set" : "Remove") + (request ? "Request" : "Response") + "Header";
        Map<String, String> args = new LinkedHashMap<>();
        args.put("name", rule.getHeaderName());
        if (set) {
            args.put("value", rule.getHeaderValue());
        }
        return filter(filterName, args);
    }

    private FilterDefinition circuitBreakerFilter(Client client) {
        Map<String, String> args = new LinkedHashMap<>();
        args.put("name", "client-" + client.getId());
        args.put("fallbackUri", "forward:/fallback/" + client.getId());
        args.put("statusCodes", "500,502,503,504");
        return filter("CircuitBreaker", args);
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
        return filter("Retry", args);
    }

    private FilterDefinition filter(String name, Map<String, String> args) {
        FilterDefinition filter = new FilterDefinition();
        filter.setName(name);
        filter.setArgs(args);
        return filter;
    }

    private int segmentCount(String prefix) {
        return (int) prefix.chars().filter(ch -> ch == '/').count();
    }
}