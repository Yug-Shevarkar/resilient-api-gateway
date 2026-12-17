package com.yug.gateway.client;

import java.time.LocalDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

@Table("clients")
public class Client {

    @Id
    private Long id;
    private String name;
    @Column("path_prefix")
    private String pathPrefix;
    @Column("base_url")
    private String baseUrl;
    @Column("timeout_ms")
    private int timeoutMs;
    private boolean enabled;
    @Column("auth_type")
    private String authType;
    @Column("rate_limit_capacity")
    private int rateLimitCapacity;
    @Column("rate_limit_refill_per_sec")
    private int rateLimitRefillPerSec;
    @Column("circuit_breaker_enabled")
    private boolean circuitBreakerEnabled;
    @Column("retry_attempts")
    private int retryAttempts;
    @Column("fallback_message")
    private String fallbackMessage;
    @Column("upstream_path_prefix")
    private String upstreamPathPrefix;
    @Column("cache_ttl_seconds")
    private int cacheTtlSeconds;
    @Column("created_at")
    private LocalDateTime createdAt;
    @Column("updated_at")
    private LocalDateTime updatedAt;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getPathPrefix() { return pathPrefix; }
    public void setPathPrefix(String pathPrefix) { this.pathPrefix = pathPrefix; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
    public int getTimeoutMs() { return timeoutMs; }
    public void setTimeoutMs(int timeoutMs) { this.timeoutMs = timeoutMs; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public String getAuthType() { return authType; }
    public void setAuthType(String authType) { this.authType = authType; }
    public int getRateLimitCapacity() { return rateLimitCapacity; }
    public void setRateLimitCapacity(int rateLimitCapacity) { this.rateLimitCapacity = rateLimitCapacity; }
    public int getRateLimitRefillPerSec() { return rateLimitRefillPerSec; }
    public void setRateLimitRefillPerSec(int rateLimitRefillPerSec) { this.rateLimitRefillPerSec = rateLimitRefillPerSec; }
    public boolean isCircuitBreakerEnabled() { return circuitBreakerEnabled; }
    public void setCircuitBreakerEnabled(boolean circuitBreakerEnabled) { this.circuitBreakerEnabled = circuitBreakerEnabled; }
    public int getRetryAttempts() { return retryAttempts; }
    public void setRetryAttempts(int retryAttempts) { this.retryAttempts = retryAttempts; }
    public String getFallbackMessage() { return fallbackMessage; }
    public void setFallbackMessage(String fallbackMessage) { this.fallbackMessage = fallbackMessage; }
    public String getUpstreamPathPrefix() { return upstreamPathPrefix; }
    public void setUpstreamPathPrefix(String upstreamPathPrefix) { this.upstreamPathPrefix = upstreamPathPrefix; }
    public int getCacheTtlSeconds() { return cacheTtlSeconds; }
    public void setCacheTtlSeconds(int cacheTtlSeconds) { this.cacheTtlSeconds = cacheTtlSeconds; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}