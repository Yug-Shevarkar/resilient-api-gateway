package com.yug.gateway.client;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.beans.factory.annotation.Value;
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

    private static final List<String> RESERVED_PREFIXES = List.of("/admin", "/actuator", "/fallback");

    private final ClientRepository repository;
    private final ApplicationEventPublisher publisher;
    private final int serverPort;

    public ClientService(ClientRepository repository, ApplicationEventPublisher publisher,
                         @Value("${server.port:8080}") int serverPort) {
        this.repository = repository;
        this.publisher = publisher;
        this.serverPort = serverPort;
    }

    public Flux<ClientResponse> findAll() {
        return repository.findAll().map(ClientResponse::from);
    }

    public Mono<ClientResponse> findById(Long id) {
        return getOrNotFound(id).map(ClientResponse::from);
    }

    public Mono<ClientResponse> create(ClientRequest request) {
        return Mono.defer(() -> {
                    validate(request);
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
                    validate(request);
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
        client.setUpstreamPathPrefix(r.upstreamPathPrefix() == null || r.upstreamPathPrefix().isBlank()
                ? null : r.upstreamPathPrefix());
        client.setCacheTtlSeconds(r.cacheTtlSeconds() != null ? r.cacheTtlSeconds() : 0);
    }

    private void validate(ClientRequest request) {
        validatePrefix(request.pathPrefix());
        validateBaseUrl(request.baseUrl());
    }

    private void validatePrefix(String prefix) {
        for (String reserved : RESERVED_PREFIXES) {
            if (prefix.equals(reserved) || prefix.startsWith(reserved + "/")) {
                throw bad("Path prefix " + reserved + " is reserved");
            }
        }
    }

    private void validateBaseUrl(String baseUrl) {
        URI uri;
        try {
            uri = URI.create(baseUrl);
        } catch (IllegalArgumentException e) {
            throw bad("Base URL is not a valid URL");
        }
        String host = uri.getHost();
        if (host == null) {
            throw bad("Base URL must include a host");
        }
        String path = uri.getRawPath();
        if ((path != null && !path.isEmpty() && !path.equals("/")) || uri.getRawQuery() != null) {
            throw bad("Base URL must not contain a path or query. Use upstreamPathPrefix for a path.");
        }
        int port = uri.getPort() != -1 ? uri.getPort() : ("https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80);
        boolean local = host.equals("localhost") || host.equals("127.0.0.1")
                || host.equals("::1") || host.equals("[::1]");
        if (local && port == serverPort) {
            throw bad("Base URL points at the gateway itself");
        }
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private Throwable conflict(DataIntegrityViolationException e) {
        return new ResponseStatusException(HttpStatus.CONFLICT,
                "A client with this name or path prefix already exists");
    }

    private void refreshRoutes() {
        publisher.publishEvent(new RefreshRoutesEvent(this));
    }
}