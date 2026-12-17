package com.yug.gateway.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import com.yug.gateway.client.ClientRepository;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class ApiKeyService {

    private static final SecureRandom RANDOM = new SecureRandom();

    public record CreatedApiKey(Long id, Long clientId, String label, String keyPrefix, String key) {
    }

    public record ApiKeyInfo(Long id, Long clientId, String label, String keyPrefix,
                             boolean enabled, LocalDateTime createdAt) {
    }

    private final ApiKeyRepository repository;
    private final ClientRepository clientRepository;

    public ApiKeyService(ApiKeyRepository repository, ClientRepository clientRepository) {
        this.repository = repository;
        this.clientRepository = clientRepository;
    }

    public Mono<CreatedApiKey> create(Long clientId, String label) {
        return clientRepository.findById(clientId)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Client " + clientId + " not found")))
                .flatMap(client -> {
                    String plainKey = generateKey();
                    ApiKey entity = new ApiKey();
                    entity.setClientId(clientId);
                    entity.setLabel(label.trim());
                    entity.setKeyPrefix(plainKey.substring(0, 10));
                    entity.setKeyHash(hash(plainKey));
                    entity.setEnabled(true);
                    entity.setCreatedAt(LocalDateTime.now());
                    return repository.save(entity)
                            .map(saved -> new CreatedApiKey(saved.getId(), clientId, saved.getLabel(),
                                    saved.getKeyPrefix(), plainKey));
                });
    }

    public Flux<ApiKeyInfo> list(Long clientId) {
        return repository.findByClientId(clientId)
                .map(k -> new ApiKeyInfo(k.getId(), k.getClientId(), k.getLabel(), k.getKeyPrefix(),
                        k.isEnabled(), k.getCreatedAt()));
    }

    public Mono<Void> revoke(Long id) {
        return repository.findById(id)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "API key " + id + " not found")))
                .flatMap(repository::delete);
    }

    public Mono<ApiKey> findActive(String plainKey) {
        return repository.findByKeyHashAndEnabledTrue(hash(plainKey));
    }

    private static String generateKey() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return "gw_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String hash(String key) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }
}
