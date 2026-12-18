
package com.yug.gateway.exception;
import com.yug.gateway.observability.RequestObservabilityFilter;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;

import reactor.core.publisher.Mono;

public final class ErrorWriter {

    public record FieldIssue(String field, String message) {
    }

    private ErrorWriter() {
    }

    public static Mono<Void> write(ServerWebExchange exchange, int status, String message,
                                   Map<String, String> headers, List<FieldIssue> issues, String path) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatusCode.valueOf(status));
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        headers.forEach((name, value) -> response.getHeaders().set(name, value));

        byte[] body = toJson(exchange, status, message, path, issues).getBytes(StandardCharsets.UTF_8);
        response.getHeaders().setContentLength(body.length);
        DataBuffer buffer = response.bufferFactory().wrap(body);
        return response.writeWith(Mono.just(buffer));
    }

    static String toJson(ServerWebExchange exchange, int status, String message, String path,
                         List<FieldIssue> issues) {
        HttpStatus resolved = HttpStatus.resolve(status);
        String error = resolved != null ? resolved.getReasonPhrase() : "Error";

        StringBuilder sb = new StringBuilder("{");
        sb.append("\"timestamp\":\"").append(Instant.now()).append("\",");
        sb.append("\"status\":").append(status).append(',');
        sb.append("\"error\":\"").append(escape(error)).append("\",");
        sb.append("\"message\":\"").append(escape(message)).append("\",");
        sb.append("\"path\":\"").append(escape(path)).append("\",");
        sb.append("\"requestId\":\"").append(escape(exchange.<String>getAttributeOrDefault(
                RequestObservabilityFilter.REQUEST_ID_ATTR, exchange.getRequest().getId()))).append('"');
        if (!issues.isEmpty()) {
            sb.append(",\"errors\":[");
            for (int i = 0; i < issues.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append("{\"field\":\"").append(escape(issues.get(i).field()))
                        .append("\",\"message\":\"").append(escape(issues.get(i).message())).append("\"}");
            }
            sb.append(']');
        }
        return sb.append('}').toString();
    }

    public static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}
