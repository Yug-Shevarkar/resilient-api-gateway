package com.yug.gateway.admin;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.yug.gateway.security.ApiKeyService;
import com.yug.gateway.security.ApiKeyService.ApiKeyInfo;
import com.yug.gateway.security.ApiKeyService.CreatedApiKey;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/admin")
public class AdminApiKeyController {

    public record CreateApiKeyRequest(@NotBlank @Size(max = 100) String label) {
    }

    private final ApiKeyService service;

    public AdminApiKeyController(ApiKeyService service) {
        this.service = service;
    }

    @PostMapping("/clients/{clientId}/api-keys")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<CreatedApiKey> create(@PathVariable Long clientId,
                                      @Valid @RequestBody CreateApiKeyRequest request) {
        return service.create(clientId, request.label());
    }

    @GetMapping("/clients/{clientId}/api-keys")
    public Flux<ApiKeyInfo> list(@PathVariable Long clientId) {
        return service.list(clientId);
    }

    @DeleteMapping("/api-keys/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> revoke(@PathVariable Long id) {
        return service.revoke(id);
    }
}