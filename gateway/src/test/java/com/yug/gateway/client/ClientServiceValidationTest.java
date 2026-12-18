package com.yug.gateway.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.event.RefreshRoutesEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class ClientServiceValidationTest {

    private ClientRepository repository;
    private ApplicationEventPublisher publisher;
    private ClientService service;

    @BeforeEach
    void setUp() {
        repository = mock(ClientRepository.class);
        publisher = mock(ApplicationEventPublisher.class);
        service = new ClientService(repository, publisher, 8080);
    }

    private ClientRequest request(String pathPrefix, String baseUrl) {
        return new ClientRequest("test-client", pathPrefix, baseUrl,
                null, null, null, null, null, null, null, null, null, null);
    }

    private void assertBadRequest(ClientRequest request, String messagePart) {
        StepVerifier.create(service.create(request))
                .expectErrorSatisfies(error -> {
                    assertThat(error).isInstanceOf(ResponseStatusException.class);
                    ResponseStatusException rse = (ResponseStatusException) error;
                    assertThat(rse.getStatusCode().value()).isEqualTo(400);
                    assertThat(rse.getReason()).contains(messagePart);
                })
                .verify();
        verify(repository, never()).save(any(Client.class));
    }

    @Test
    void rejectsReservedPathPrefixes() {
        assertBadRequest(request("/admin", "http://localhost:8081"), "reserved");
        assertBadRequest(request("/actuator/foo", "http://localhost:8081"), "reserved");
        assertBadRequest(request("/fallback", "http://localhost:8081"), "reserved");
    }

    @Test
    void rejectsBaseUrlWithAPath() {
        assertBadRequest(request("/shop", "http://localhost:8081/api"), "must not contain a path");
    }

    @Test
    void rejectsBaseUrlWithAQuery() {
        assertBadRequest(request("/shop", "http://localhost:8081?x=1"), "must not contain a path");
    }

    @Test
    void rejectsBaseUrlPointingAtTheGatewayItself() {
        assertBadRequest(request("/loop", "http://localhost:8080"), "gateway itself");
        assertBadRequest(request("/loop", "http://127.0.0.1:8080"), "gateway itself");
    }

    @Test
    void acceptsAValidClientAndRefreshesRoutes() {
        when(repository.save(any(Client.class))).thenAnswer(inv -> Mono.just(inv.getArgument(0)));

        StepVerifier.create(service.create(request("/shop", "http://localhost:8081")))
                .assertNext(response -> {
                    assertThat(response.pathPrefix()).isEqualTo("/shop");
                    assertThat(response.authType()).isEqualTo("NONE");
                    assertThat(response.retryAttempts()).isEqualTo(2);
                    assertThat(response.circuitBreakerEnabled()).isTrue();
                })
                .verifyComplete();

        verify(publisher).publishEvent(any(RefreshRoutesEvent.class));
    }
}
