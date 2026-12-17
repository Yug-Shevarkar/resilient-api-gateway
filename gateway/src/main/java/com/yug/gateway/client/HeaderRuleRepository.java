package com.yug.gateway.client;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface HeaderRuleRepository extends ReactiveCrudRepository<HeaderRule, Long> {

    Flux<HeaderRule> findByClientId(Long clientId);

    Mono<Void> deleteByClientId(Long clientId);
}