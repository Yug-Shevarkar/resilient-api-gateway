package com.yug.servicea;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;

@RestController
public class EchoController {

    @Value("${spring.application.name}")
    private String serviceName;

    @GetMapping("/time")
    public Map<String, String> time() {
        return Map.of("service", serviceName, "time", Instant.now().toString());
    }

    @GetMapping("/echo/**")
    public Map<String, Object> echo(HttpServletRequest request, @RequestHeader Map<String, String> headers) {
        Map<String, String> sorted = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        sorted.putAll(headers);
        return Map.of("service", serviceName, "path", request.getRequestURI(), "headers", sorted);
    }
}
