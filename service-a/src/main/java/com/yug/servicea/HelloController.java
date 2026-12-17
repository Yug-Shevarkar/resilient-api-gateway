package com.yug.servicea;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HelloController {

    @GetMapping("/hello")
    public Map<String, String> hello() {
        return Map.of("service", "service-a", "message", "Hello from service-a");
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("service", "service-a", "status", "UP");
    }
}