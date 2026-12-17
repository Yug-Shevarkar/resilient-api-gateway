package com.yug.gateway.exception;

import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.support.WebExchangeBindException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import org.springframework.web.server.WebExceptionHandler;

import reactor.core.publisher.Mono;

@Component
@Order(-2)
public class GlobalErrorHandler implements WebExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalErrorHandler.class);

    @Override
    public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
        if (exchange.getResponse().isCommitted()) {
            return Mono.error(ex);
        }

        String path = exchange.getRequest().getPath().value();
        int status;
        String message;
        List<ErrorWriter.FieldIssue> issues = List.of();

        if (ex instanceof WebExchangeBindException bind) {
            status = 400;
            message = "Validation failed";
            issues = bind.getFieldErrors().stream()
                    .map(fe -> new ErrorWriter.FieldIssue(fe.getField(),
                            fe.getDefaultMessage() != null ? fe.getDefaultMessage() : "invalid value"))
                    .toList();
        } else if (ex instanceof ServerWebInputException) {
            status = 400;
            message = "Malformed or invalid request";
        } else if (ex instanceof ResponseStatusException rse) {
            status = rse.getStatusCode().value();
            HttpStatus resolved = HttpStatus.resolve(status);
            message = rse.getReason() != null ? rse.getReason()
                    : (resolved != null ? resolved.getReasonPhrase() : "Error");
        } else {
            log.error("Unhandled error on {}", path, ex);
            status = 500;
            message = "Unexpected internal error";
        }
        return ErrorWriter.write(exchange, status, message, Map.of(), issues, path);
    }
}
