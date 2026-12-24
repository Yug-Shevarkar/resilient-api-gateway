package com.yug.gateway.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.ConnectException;
import java.util.concurrent.TimeoutException;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ResponseStatusException;

class GlobalErrorHandlerTest {

    private final GlobalErrorHandler handler = new GlobalErrorHandler();

    private int statusFor(Throwable error) {
        MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.get("/x").build());
        handler.handle(exchange, error).block();
        return exchange.getResponse().getStatusCode().value();
    }

    @Test
    void connectionRefusedBecomes502() {
        assertThat(statusFor(new RuntimeException("wrapped", new ConnectException("refused")))).isEqualTo(502);
    }

    @Test
    void timeoutBecomes504() {
        assertThat(statusFor(new TimeoutException("slow"))).isEqualTo(504);
    }

    @Test
    void responseStatusExceptionKeepsItsStatus() {
        assertThat(statusFor(new ResponseStatusException(HttpStatus.NOT_FOUND))).isEqualTo(404);
    }

    @Test
    void anythingElseIs500() {
        assertThat(statusFor(new IllegalStateException("boom"))).isEqualTo(500);
    }
}