package com.yug.gateway.client;

import java.time.LocalDateTime;

public record ClientResponse(
        Long id,
        String name,
        String pathPrefix,
        String baseUrl,
        int timeoutMs,
        boolean enabled,
        String authType,
        int rateLimitCapacity,
        int rateLimitRefillPerSec,
        boolean circuitBreakerEnabled,
        int retryAttempts,
        String fallbackMessage,
        String upstreamPathPrefix,
        int cacheTtlSeconds,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static ClientResponse from(Client c) {
        return new ClientResponse(c.getId(), c.getName(), c.getPathPrefix(), c.getBaseUrl(),
                c.getTimeoutMs(), c.isEnabled(), c.getAuthType(), c.getRateLimitCapacity(),
                c.getRateLimitRefillPerSec(), c.isCircuitBreakerEnabled(), c.getRetryAttempts(),
                c.getFallbackMessage(), c.getUpstreamPathPrefix(), c.getCacheTtlSeconds(),
                c.getCreatedAt(), c.getUpdatedAt());
    }
}