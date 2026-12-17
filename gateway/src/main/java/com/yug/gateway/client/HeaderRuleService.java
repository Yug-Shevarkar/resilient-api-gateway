package com.yug.gateway.client;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class HeaderRuleService {

    private static final Set<String> FORBIDDEN_HEADERS = Set.of(
            "host", "content-length", "transfer-encoding", "connection", "upgrade", "te", "keep-alive");

    public record HeaderRuleRequest(
            @NotBlank @Pattern(regexp = "^(REQUEST|RESPONSE)$", message = "must be REQUEST or RESPONSE")
            String direction,
            @NotBlank @Pattern(regexp = "^(SET|REMOVE)$", message = "must be SET or REMOVE")
            String action,
            @NotBlank @Size(max = 100)
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "may only contain letters, digits and hyphens")
            String name,
            @Size(max = 500)
            @Pattern(regexp = "^[^{}\\r\\n]*$", message = "must not contain braces or line breaks")
            String value) {
    }

    public record HeaderRulesRequest(@NotNull @Size(max = 20) List<@Valid HeaderRuleRequest> rules) {
    }

    public record HeaderRuleResponse(Long id, Long clientId, String direction, String action,
                                     String name, String value) {
    }

    private final HeaderRuleRepository repository;
    private final ClientRepository clientRepository;
    private final ApplicationEventPublisher publisher;
    private final TransactionalOperator transactionalOperator;

    public HeaderRuleService(HeaderRuleRepository repository, ClientRepository clientRepository,
                             ApplicationEventPublisher publisher, ReactiveTransactionManager transactionManager) {
        this.repository = repository;
        this.clientRepository = clientRepository;
        this.publisher = publisher;
        this.transactionalOperator = TransactionalOperator.create(transactionManager);
    }

    public Flux<HeaderRuleResponse> list(Long clientId) {
        return requireClient(clientId)
                .thenMany(repository.findByClientId(clientId))
                .map(this::toResponse);
    }

    public Flux<HeaderRuleResponse> replaceAll(Long clientId, List<HeaderRuleRequest> requests) {
        Mono<List<HeaderRule>> work = repository.deleteByClientId(clientId)
                .thenMany(Flux.fromIterable(requests).concatMap(r -> repository.save(toEntity(clientId, r))))
                .collectList();

        return requireClient(clientId)
                .then(Mono.fromRunnable(() -> validate(requests)))
                .then(transactionalOperator.transactional(work))
                .doOnSuccess(saved -> publisher.publishEvent(new RefreshRoutesEvent(this)))
                .flatMapMany(saved -> Flux.fromIterable(saved).map(this::toResponse));
    }

    private Mono<Client> requireClient(Long id) {
        return clientRepository.findById(id)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Client " + id + " not found")));
    }

    private void validate(List<HeaderRuleRequest> requests) {
        Set<String> seen = new HashSet<>();
        for (HeaderRuleRequest r : requests) {
            String lower = r.name().toLowerCase(Locale.ROOT);
            if (FORBIDDEN_HEADERS.contains(lower)) {
                throw bad("Header " + r.name() + " cannot be modified");
            }
            if ("SET".equals(r.action()) && (r.value() == null || r.value().isBlank())) {
                throw bad("SET rules need a value (header " + r.name() + ")");
            }
            if (!seen.add(r.direction() + ":" + lower)) {
                throw bad("Duplicate rule for header " + r.name() + " in direction " + r.direction());
            }
        }
    }

    private ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }

    private HeaderRule toEntity(Long clientId, HeaderRuleRequest r) {
        HeaderRule rule = new HeaderRule();
        rule.setClientId(clientId);
        rule.setDirection(r.direction());
        rule.setAction(r.action());
        rule.setHeaderName(r.name());
        rule.setHeaderValue("SET".equals(r.action()) ? r.value() : null);
        rule.setCreatedAt(LocalDateTime.now());
        return rule;
    }

    private HeaderRuleResponse toResponse(HeaderRule r) {
        return new HeaderRuleResponse(r.getId(), r.getClientId(), r.getDirection(), r.getAction(),
                r.getHeaderName(), r.getHeaderValue());
    }
}
