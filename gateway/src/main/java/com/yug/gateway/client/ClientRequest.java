package com.yug.gateway.client;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ClientRequest(
        @NotBlank @Size(max = 100) String name,
        @NotBlank @Size(max = 100)
        @Pattern(regexp = "^/[A-Za-z0-9_-]+(/[A-Za-z0-9_-]+)*$",
                message = "must look like /orders or /api/orders")
        String pathPrefix,
        @NotBlank @Size(max = 500)
        @Pattern(regexp = "^https?://\\S+$", message = "must start with http:// or https://")
        String baseUrl,
        @Min(100) @Max(120000) Integer timeoutMs,
        Boolean enabled) {
}