package com.yug.gateway.client;

import java.time.LocalDateTime;

public record ClientResponse(
        Long id,
        String name,
        String pathPrefix,
        String baseUrl,
        int timeoutMs,
        boolean enabled,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static ClientResponse from(Client c) {
        return new ClientResponse(c.getId(), c.getName(), c.getPathPrefix(), c.getBaseUrl(),
                c.getTimeoutMs(), c.isEnabled(), c.getCreatedAt(), c.getUpdatedAt());
    }
}