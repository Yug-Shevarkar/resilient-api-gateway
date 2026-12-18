package com.yug.gateway.observability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.WebFilterChain;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import reactor.core.publisher.Mono;

class RequestObservabilityFilterTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final RequestObservabilityFilter filter = new RequestObservabilityFilter(registry, false);

    private MockServerWebExchange exchange(String requestId) {
        MockServerHttpRequest request = requestId == null
                ? MockServerHttpRequest.get("/hello").build()
                : MockServerHttpRequest.get("/hello").header("X-Request-Id", requestId).build();
        return MockServerWebExchange.from(request);
    }

    private WebFilterChain okChain(AtomicReference<String> forwardedId) {
        return ex -> {
            forwardedId.set(ex.getRequest().getHeaders().getFirst("X-Request-Id"));
            ex.getResponse().setStatusCode(HttpStatus.OK);
            return ex.getResponse().setComplete();
        };
    }

    @Test
    void generatesAnIdAndForwardsItUpstream() {
        MockServerWebExchange exchange = exchange(null);
        AtomicReference<String> forwarded = new AtomicReference<>();

        filter.filter(exchange, okChain(forwarded)).block();

        String responseId = exchange.getResponse().getHeaders().getFirst("X-Request-Id");
        assertThat(responseId).isNotBlank();
        assertThat(forwarded.get()).isEqualTo(responseId);
    }

    @Test
    void keepsAValidIncomingId() {
        MockServerWebExchange exchange = exchange("trace-id-12345");
        AtomicReference<String> forwarded = new AtomicReference<>();

        filter.filter(exchange, okChain(forwarded)).block();

        assertThat(exchange.getResponse().getHeaders().getFirst("X-Request-Id")).isEqualTo("trace-id-12345");
        assertThat(forwarded.get()).isEqualTo("trace-id-12345");
    }

    @Test
    void replacesAnInvalidIncomingId() {
        MockServerWebExchange exchange = exchange("bad id!");

        filter.filter(exchange, okChain(new AtomicReference<>())).block();

        assertThat(exchange.getResponse().getHeaders().getFirst("X-Request-Id"))
                .isNotEqualTo("bad id!")
                .matches("^[A-Za-z0-9._-]{8,64}$");
    }

    @Test
    void recordsATimerTaggedWithTheStatus() {
        filter.filter(exchange(null), okChain(new AtomicReference<>())).block();

        assertThat(registry.find("gateway.requests").tag("status", "200").tag("clientId", "none").timer())
                .isNotNull()
                .satisfies(timer -> assertThat(timer.count()).isEqualTo(1));
    }

    @Test
    void recordsThe404StatusWhenTheChainFails() {
        WebFilterChain failing = ex -> Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND));

        assertThatThrownBy(() -> filter.filter(exchange(null), failing).block())
                .isInstanceOf(ResponseStatusException.class);

        assertThat(registry.find("gateway.requests").tag("status", "404").timer()).isNotNull();
    }
}