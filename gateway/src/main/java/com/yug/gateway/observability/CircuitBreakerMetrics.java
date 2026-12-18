package com.yug.gateway.observability;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;

/** Exposes each circuit breaker's state and failure rate as gauges, including breakers created later. */
@Component
public class CircuitBreakerMetrics {

    private final MeterRegistry meterRegistry;

    public CircuitBreakerMetrics(ObjectProvider<CircuitBreakerRegistry> registryProvider,
                                 MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
        CircuitBreakerRegistry registry = registryProvider.getIfAvailable();
        if (registry == null) {
            return;
        }
        registry.getAllCircuitBreakers().forEach(this::bind);
        registry.getEventPublisher().onEntryAdded(event -> bind(event.getAddedEntry()));
    }

    private void bind(CircuitBreaker cb) {
        Gauge.builder("gateway.circuitbreaker.state", cb, c -> stateValue(c.getState()))
                .description("0=closed, 1=open, 2=half-open, 3=other")
                .tag("name", cb.getName())
                .register(meterRegistry);
        Gauge.builder("gateway.circuitbreaker.failure.rate", cb, c -> c.getMetrics().getFailureRate())
                .description("Failure rate in percent, -1 until enough calls were recorded")
                .tag("name", cb.getName())
                .register(meterRegistry);
    }

    private static double stateValue(CircuitBreaker.State state) {
        return switch (state) {
            case CLOSED -> 0;
            case OPEN -> 1;
            case HALF_OPEN -> 2;
            default -> 3;
        };
    }
}
