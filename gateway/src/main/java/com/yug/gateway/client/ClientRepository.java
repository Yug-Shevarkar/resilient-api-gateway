package com.yug.gateway.client;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;

import reactor.core.publisher.Flux;

public interface ClientRepository extends ReactiveCrudRepository<Client, Long> {

    Flux<Client> findByEnabledTrue();
}