package com.yug.gateway.resilience;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.cloud.gateway.support.ServerWebExchangeUtils;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import com.yug.gateway.client.ClientRepository;
import com.yug.gateway.exception.ErrorWriter;

import reactor.core.publisher.Mono;

@RestController
public class FallbackController {

    private static final String DEFAULT_MESSAGE =
            "The service is temporarily unavailable. Please try again later.";

    private final ClientRepository clientRepository;

    public FallbackController(ClientRepository clientRepository) {
        this.clientRepository = clientRepository;
    }

    @RequestMapping("/fallback/{clientId}")
    public Mono<Void> fallback(@PathVariable Long clientId, ServerWebExchange exchange) {
        return clientRepository.findById(clientId)
                .map(client -> client.getFallbackMessage() != null ? client.getFallbackMessage() : DEFAULT_MESSAGE)
                .defaultIfEmpty(DEFAULT_MESSAGE)
                .onErrorReturn(DEFAULT_MESSAGE)
                .flatMap(message -> ErrorWriter.write(exchange, 503, message,
                        Map.of("X-Fallback", "true"), List.of(), originalPath(exchange)));
    }

    private String originalPath(ServerWebExchange exchange) {
        Set<URI> originals = exchange.getAttribute(ServerWebExchangeUtils.GATEWAY_ORIGINAL_REQUEST_URL_ATTR);
        if (originals != null && !originals.isEmpty()) {
            return originals.iterator().next().getPath();
        }
        return exchange.getRequest().getPath().value();
    }
}