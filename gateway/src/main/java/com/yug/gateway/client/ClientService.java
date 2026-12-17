package com.yug.gateway.client;

import java.time.LocalDateTime;
import java.util.List;

import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class ClientService {

    private static final List<String> RESERVED_PREFIXES = List.of("/admin", "/actuator");

    private final ClientRepository repository;
    private final ApplicationEventPublisher publisher;

    public ClientService(ClientRepository repository, ApplicationEventPublisher publisher) {
        this.repository = repository;
        this.publisher = publisher;
    }

    public Flux<ClientResponse> findAll() {
        return repository.findAll().map(ClientResponse::from);
    }

    public Mono<ClientResponse> findById(Long id) {
        return getOrNotFound(id).map(ClientResponse::from);
    }

    public Mono<ClientResponse> create(ClientRequest request) {
        return Mono.defer(() -> {
                    validatePrefix(request.pathPrefix());
                    Client client = new Client();
                    apply(client, request);
                    LocalDateTime now = LocalDateTime.now();
                    client.setCreatedAt(now);
                    client.setUpdatedAt(now);
                    return repository.save(client);
                })
                .onErrorMap(DataIntegrityViolationException.class, this::conflict)
                .doOnSuccess(saved -> refreshRoutes())
                .map(ClientResponse::from);
    }

    public Mono<ClientResponse> update(Long id, ClientRequest request) {
        return getOrNotFound(id)
                .flatMap(existing -> {
                    validatePrefix(request.pathPrefix());
                    apply(existing, request);
                    existing.setUpdatedAt(LocalDateTime.now());
                    return repository.save(existing);
                })
                .onErrorMap(DataIntegrityViolationException.class, this::conflict)
                .doOnSuccess(saved -> refreshRoutes())
                .map(ClientResponse::from);
    }

    public Mono<Void> delete(Long id) {
        return getOrNotFound(id)
                .flatMap(repository::delete)
                .doOnSuccess(v -> refreshRoutes());
    }

    private Mono<Client> getOrNotFound(Long id) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Client " + id + " not found")));
    }

    private void apply(Client client, ClientRequest r) {
        client.setName(r.name().trim());
        client.setPathPrefix(r.pathPrefix());
        client.setBaseUrl(r.baseUrl());
        client.setTimeoutMs(r.timeoutMs() != null ? r.timeoutMs() : 5000);
        client.setEnabled(r.enabled() == null || r.enabled());
        client.setAuthType(r.authType() != null ? r.authType() : "NONE");
        client.setRateLimitCapacity(r.rateLimitCapacity() != null ? r.rateLimitCapacity() : 20);
        client.setRateLimitRefillPerSec(r.rateLimitRefillPerSec() != null ? r.rateLimitRefillPerSec() : 10);
        client.setCircuitBreakerEnabled(r.circuitBreakerEnabled() == null || r.circuitBreakerEnabled());
        client.setRetryAttempts(r.retryAttempts() != null ? r.retryAttempts() : 2);
        client.setFallbackMessage(r.fallbackMessage() == null || r.fallbackMessage().isBlank()
                ? null : r.fallbackMessage().trim());
    }

    private void validatePrefix(String prefix) {
        for (String reserved : RESERVED_PREFIXES) {
            if (prefix.equals(reserved) || prefix.startsWith(reserved + "/")) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "Path prefix " + reserved + " is reserved");
            }
        }
    }

    private Throwable conflict(DataIntegrityViolationException e) {
        return new ResponseStatusException(HttpStatus.CONFLICT,
                "A client with this name or path prefix already exists");
    }

    private void refreshRoutes() {
        publisher.publishEvent(new RefreshRoutesEvent(this));
    }
}