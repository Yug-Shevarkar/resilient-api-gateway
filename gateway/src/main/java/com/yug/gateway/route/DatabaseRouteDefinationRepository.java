package com.yug.gateway.route;

import java.net.URI;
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
public class DatabaseRouteDefinationRepository implements RouteDefinitionRepository {

    private final ClientRepository clientRepository;

    public DatabaseRouteDefinationRepository(ClientRepository clientRepository) {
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
        definition.setFilters(List.of(new FilterDefinition("StripPrefix=" + segmentCount(client.getPathPrefix()))));
        definition.setMetadata(Map.of(
                "response-timeout", client.getTimeoutMs(),
                "connect-timeout", 2000));
        return definition;
    }

    private int segmentCount(String prefix) {
        return (int) prefix.chars().filter(ch -> ch == '/').count();
    }
}