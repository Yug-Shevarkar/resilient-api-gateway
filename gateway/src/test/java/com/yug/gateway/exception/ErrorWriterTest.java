package com.yug.gateway.exception;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;

import com.yug.gateway.observability.RequestObservabilityFilter;

class ErrorWriterTest {

    private MockServerWebExchange exchange() {
        return MockServerWebExchange.from(MockServerHttpRequest.get("/x").build());
    }

    @Test
    void buildsTheStandardErrorShape() {
        String json = ErrorWriter.toJson(exchange(), 404, "Not here", "/x", List.of());

        assertThat(json)
                .contains("\"status\":404", "\"error\":\"Not Found\"", "\"message\":\"Not here\"",
                        "\"path\":\"/x\"", "\"timestamp\":\"", "\"requestId\":\"")
                .doesNotContain("\"errors\"");
    }

    @Test
    void includesFieldIssuesWhenPresent() {
        String json = ErrorWriter.toJson(exchange(), 400, "Validation failed", "/x",
                List.of(new ErrorWriter.FieldIssue("name", "must not be blank")));

        assertThat(json).contains("\"errors\":[{\"field\":\"name\",\"message\":\"must not be blank\"}]");
    }

    @Test
    void escapesQuotesNewlinesAndControlCharacters() {
        String json = ErrorWriter.toJson(exchange(), 400, "say \"hi\"\nnow" + (char) 1, "/x", List.of());

        assertThat(json).contains("say \\\"hi\\\"\\nnow\\u0001");
    }

    @Test
    void usesTheGatewayRequestIdWhenPresent() {
        MockServerWebExchange exchange = exchange();
        exchange.getAttributes().put(RequestObservabilityFilter.REQUEST_ID_ATTR, "abc-12345");

        String json = ErrorWriter.toJson(exchange, 500, "boom", "/x", List.of());

        assertThat(json).contains("\"requestId\":\"abc-12345\"");
    }
}