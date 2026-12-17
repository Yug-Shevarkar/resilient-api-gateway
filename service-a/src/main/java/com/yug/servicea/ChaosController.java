package com.yug.servicea;

import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ChaosController {

    @Value("${spring.application.name}")
    private String serviceName;

    @GetMapping("/fail")
    public ResponseEntity<Map<String, String>> fail() {
        return ResponseEntity.status(500)
                .body(Map.of("service", serviceName, "error", "simulated failure"));
    }

    @GetMapping("/slow")
    public Map<String, String> slow(@RequestParam(defaultValue = "3000") long ms) throws InterruptedException {
        Thread.sleep(Math.min(ms, 30000));
        return Map.of("service", serviceName, "message", "responded after " + ms + " ms");
    }

    @GetMapping("/flaky")
    public ResponseEntity<Map<String, String>> flaky(@RequestParam(defaultValue = "50") int failPercent) {
        if (ThreadLocalRandom.current().nextInt(100) < failPercent) {
            return ResponseEntity.status(500)
                    .body(Map.of("service", serviceName, "error", "random failure"));
        }
        return ResponseEntity.ok(Map.of("service", serviceName, "message", "flaky call succeeded"));
    }
}