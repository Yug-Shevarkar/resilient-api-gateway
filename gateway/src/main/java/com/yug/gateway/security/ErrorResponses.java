package com.yug.gateway.security;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ServerWebExchange;

import com.yug.gateway.exception.ErrorWriter;

import reactor.core.publisher.Mono;

public final class ErrorResponses {

    private ErrorResponses() {
    }

    public static Mono<Void> write(ServerWebExchange exchange, HttpStatus status, String message) {
        return write(exchange, status, message, Map.of());
    }

    public static Mono<Void> write(ServerWebExchange exchange, HttpStatus status, String message,
                                   Map<String, String> headers) {
        return ErrorWriter.write(exchange, status.value(), message, headers, List.of(),
                exchange.getRequest().getPath().value());
    }
}