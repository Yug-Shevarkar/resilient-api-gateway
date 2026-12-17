package com.yug.gateway.security;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface ApiKeyRepository extends ReactiveCrudRepository<ApiKey, Long> {

    Mono<ApiKey> findByKeyHashAndEnabledTrue(String keyHash);

    Flux<ApiKey> findByClientId(Long clientId);
}