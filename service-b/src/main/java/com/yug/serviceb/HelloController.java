package com.yug.serviceb;

import java.util.Map;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HelloController {

    @GetMapping("/hello")
    public Map<String, String> hello() {
        return Map.of("service", "service-b", "message", "Hello from service-b");
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("service", "service-b", "status", "UP");
    }
}