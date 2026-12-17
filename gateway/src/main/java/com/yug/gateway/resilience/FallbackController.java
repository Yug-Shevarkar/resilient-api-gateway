package com.yug.gateway.resilience;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.yug.gateway.client.ClientRepository;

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
    public Mono<ResponseEntity<Map<String, Object>>> fallback(@PathVariable Long clientId) {
        return clientRepository.findById(clientId)
                .map(client -> client.getFallbackMessage() != null ? client.getFallbackMessage() : DEFAULT_MESSAGE)
                .defaultIfEmpty(DEFAULT_MESSAGE)
                .onErrorReturn(DEFAULT_MESSAGE)
                .map(message -> ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                        .header("X-Fallback", "true")
                        .body(Map.<String, Object>of(
                                "status", 503,
                                "error", "Service Unavailable",
                                "message", message,
                                "clientId", clientId)));
    }
}
