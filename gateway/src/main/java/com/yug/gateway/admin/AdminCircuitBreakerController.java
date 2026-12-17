package com.yug.gateway.admin;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;

@RestController
@RequestMapping("/admin/circuit-breakers")
public class AdminCircuitBreakerController {

    private final ObjectProvider<CircuitBreakerRegistry> registryProvider;

    public AdminCircuitBreakerController(ObjectProvider<CircuitBreakerRegistry> registryProvider) {
        this.registryProvider = registryProvider;
    }

    @GetMapping
    public Map<String, Object> states() {
        CircuitBreakerRegistry registry = registryProvider.getIfAvailable();
        if (registry == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Circuit breaker registry is not available");
        }
        Map<String, Object> result = new TreeMap<>();
        registry.getAllCircuitBreakers().forEach(cb -> {
            CircuitBreaker.Metrics metrics = cb.getMetrics();
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("state", cb.getState().name());
            info.put("failureRatePercent", metrics.getFailureRate());
            info.put("bufferedCalls", metrics.getNumberOfBufferedCalls());
            info.put("failedCalls", metrics.getNumberOfFailedCalls());
            info.put("notPermittedCalls", metrics.getNumberOfNotPermittedCalls());
            result.put(cb.getName(), info);
        });
        return result;
    }
}