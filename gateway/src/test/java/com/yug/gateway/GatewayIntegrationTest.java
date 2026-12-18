package com.yug.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.EntityExchangeResult;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.WireMock;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "gateway.admin.key=" + GatewayIntegrationTest.ADMIN_KEY,
        "gateway.jwt.secret=" + GatewayIntegrationTest.JWT_SECRET,
        "gateway.access-log.enabled=false",
        "management.server.port=0"
})
class GatewayIntegrationTest {

    static final String ADMIN_KEY = "test-admin-key";
    static final String JWT_SECRET = "test-jwt-secret-that-is-longer-than-32-bytes";

    static final GenericContainer<?> POSTGRES = new GenericContainer<>(DockerImageName.parse("postgres:16-alpine"))
            .withEnv("POSTGRES_DB", "gatewaydb")
            .withEnv("POSTGRES_USER", "gateway")
            .withEnv("POSTGRES_PASSWORD", "gateway_pass")
            .withExposedPorts(5432)
            .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*\\n", 2));

    static final GenericContainer<?> REDIS = new GenericContainer<>(DockerImageName.parse("redis:7-alpine"))
            .withExposedPorts(6379);

    static final WireMockServer WIREMOCK = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    static {
        POSTGRES.start();
        REDIS.start();
        WIREMOCK.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String dbHostPort = POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432);
        registry.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + dbHostPort + "/gatewaydb");
        registry.add("spring.r2dbc.username", () -> "gateway");
        registry.add("spring.r2dbc.password", () -> "gateway_pass");
        registry.add("spring.flyway.url", () -> "jdbc:postgresql://" + dbHostPort + "/gatewaydb");
        registry.add("spring.flyway.user", () -> "gateway");
        registry.add("spring.flyway.password", () -> "gateway_pass");
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Value("${local.server.port}")
    int port;

    WebTestClient web;

    record Resp(int status, HttpHeaders headers, String body) {
    }

    @BeforeEach
    void setUp() {
        web = WebTestClient.bindToServer()
                .baseUrl("http://127.0.0.1:" + port)
                .responseTimeout(Duration.ofSeconds(10))
                .build();
        WIREMOCK.resetAll();
    }

    // ---------- helpers ----------

    private Resp call(String uri, String... headerPairs) {
        EntityExchangeResult<String> result = web.get().uri(uri)
                .headers(h -> {
                    for (int i = 0; i < headerPairs.length; i += 2) {
                        h.set(headerPairs[i], headerPairs[i + 1]);
                    }
                })
                .exchange()
                .expectBody(String.class)
                .returnResult();
        return toResp(result);
    }

    private Resp admin(HttpMethod method, String uri, Object body) {
        WebTestClient.RequestBodySpec spec = web.method(method).uri(uri)
                .header("X-Admin-Key", ADMIN_KEY)
                .contentType(MediaType.APPLICATION_JSON);
        WebTestClient.ResponseSpec response = body == null ? spec.exchange() : spec.bodyValue(body).exchange();
        return toResp(response.expectBody(String.class).returnResult());
    }

    private Resp toResp(EntityExchangeResult<String> result) {
        return new Resp(result.getStatus().value(), result.getResponseHeaders(),
                result.getResponseBody() == null ? "" : result.getResponseBody());
    }

    private static String uniquePrefix() {
        return "/t" + Long.toHexString(System.nanoTime());
    }

    private long createClient(String prefix, Map<String, Object> overrides) {
        Map<String, Object> body = new HashMap<>();
        body.put("name", "it-" + prefix.substring(1));
        body.put("pathPrefix", prefix);
        body.put("baseUrl", "http://127.0.0.1:" + WIREMOCK.port());
        body.put("rateLimitCapacity", 100000);
        body.put("rateLimitRefillPerSec", 100000);
        body.putAll(overrides);
        Resp response = admin(HttpMethod.POST, "/admin/clients", body);
        assertThat(response.status()).as("create client: " + response.body()).isIn(200, 201);
        return extractLong(response.body(), "\"id\"\\s*:\\s*(\\d+)");
    }

    private static long extractLong(String json, String regex) {
        Matcher m = Pattern.compile(regex).matcher(json);
        assertThat(m.find()).as("pattern " + regex + " in " + json).isTrue();
        return Long.parseLong(m.group(1));
    }

    private static String extractString(String json, String field) {
        Matcher m = Pattern.compile("\"" + field + "\"\\s*:\\s*\"([^\"]+)\"").matcher(json);
        assertThat(m.find()).as("field " + field + " in " + json).isTrue();
        return m.group(1);
    }

    private void eventually(BooleanSupplier condition, String what) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(200);
        }
        fail("Timed out waiting for: " + what);
    }

    /** Routes are refreshed asynchronously, so wait until the gateway stops answering 404. */
    private void waitForRoute(String path, String... headerPairs) throws InterruptedException {
        eventually(() -> call(path, headerPairs).status() != 404, "route " + path);
    }

    private void stubJson(String path, int status, String body) {
        WIREMOCK.stubFor(WireMock.get(WireMock.urlEqualTo(path))
                .willReturn(WireMock.aResponse().withStatus(status)
                        .withHeader("Content-Type", "application/json").withBody(body)));
    }

    private static int upstreamCount(String path) {
        return WIREMOCK.countRequestsMatching(
                WireMock.getRequestedFor(WireMock.urlEqualTo(path)).build()).getCount();
    }

    // ---------- admin API and error format ----------

    @Test
    void adminApiRejectsMissingKeyWithTheStandardError() {
        Resp response = call("/admin/clients");

        assertThat(response.status()).isEqualTo(401);
        assertThat(response.body()).contains("\"status\":401", "\"message\":", "\"path\":\"/admin/clients\"",
                "\"requestId\":");
    }

    @Test
    void invalidClientReturnsFieldErrors() {
        Resp response = admin(HttpMethod.POST, "/admin/clients",
                Map.of("name", "", "pathPrefix", "nope", "baseUrl", "ftp://x"));

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains("\"errors\"", "pathPrefix", "baseUrl", "name");
    }

    @Test
    void duplicatePathPrefixReturns409() {
        String prefix = uniquePrefix();
        createClient(prefix, Map.of());

        Resp second = admin(HttpMethod.POST, "/admin/clients", Map.of(
                "name", "another-" + prefix.substring(1), "pathPrefix", prefix,
                "baseUrl", "http://127.0.0.1:" + WIREMOCK.port()));

        assertThat(second.status()).isEqualTo(409);
    }

    @Test
    void unknownPathReturnsTheStandardNotFoundError() {
        Resp response = call("/does-not-exist-" + System.nanoTime());

        assertThat(response.status()).isEqualTo(404);
        assertThat(response.body()).contains("\"status\":404", "\"requestId\":");
    }

    // ---------- routing ----------

    @Test
    void routesToTheUpstreamAndPropagatesTheRequestId() throws Exception {
        String prefix = uniquePrefix();
        stubJson("/hello", 200, "{\"ok\":true}");
        createClient(prefix, Map.of());
        waitForRoute(prefix + "/hello");

        Resp response = call(prefix + "/hello", "X-Request-Id", "trace-id-12345");

        assertThat(response.status()).isEqualTo(200);
        assertThat(response.body()).contains("\"ok\":true");
        assertThat(response.headers().getFirst("X-Request-Id")).isEqualTo("trace-id-12345");
        WIREMOCK.verify(WireMock.getRequestedFor(WireMock.urlEqualTo("/hello"))
                .withHeader("X-Request-Id", WireMock.equalTo("trace-id-12345")));

        Resp generated = call(prefix + "/hello");
        assertThat(generated.headers().getFirst("X-Request-Id")).isNotBlank();
    }

    @Test
    void deletingAClientRemovesItsRouteAtRuntime() throws Exception {
        String prefix = uniquePrefix();
        stubJson("/hello", 200, "{\"ok\":true}");
        long id = createClient(prefix, Map.of());
        waitForRoute(prefix + "/hello");
        assertThat(call(prefix + "/hello").status()).isEqualTo(200);

        Resp deleted = admin(HttpMethod.DELETE, "/admin/clients/" + id, null);
        assertThat(deleted.status()).isIn(200, 204);

        eventually(() -> call(prefix + "/hello").status() == 404, "route removed");
    }

    // ---------- request transformation ----------

    @Test
    void rewritesThePathAndAppliesHeaderRules() throws Exception {
        String prefix = uniquePrefix();
        stubJson("/api/items", 200, "{\"items\":[]}");
        long id = createClient(prefix, Map.of("upstreamPathPrefix", "/api"));
        waitForRoute(prefix + "/items");

        Resp rules = admin(HttpMethod.PUT, "/admin/clients/" + id + "/header-rules", Map.of("rules", List.of(
                Map.of("direction", "REQUEST", "action", "SET", "name", "X-Gateway", "value", "resilient-gw"),
                Map.of("direction", "REQUEST", "action", "REMOVE", "name", "X-Debug"),
                Map.of("direction", "RESPONSE", "action", "SET", "name", "X-Served-By", "value", "gateway"))));
        assertThat(rules.status()).isEqualTo(200);

        eventually(() -> "gateway".equals(
                call(prefix + "/items", "X-Debug", "1").headers().getFirst("X-Served-By")), "header rules applied");

        WIREMOCK.verify(WireMock.getRequestedFor(WireMock.urlEqualTo("/api/items"))
                .withHeader("X-Gateway", WireMock.equalTo("resilient-gw"))
                .withoutHeader("X-Debug"));
    }

    @Test
    void headerRulesCannotModifyHostOrContentLength() {
        String prefix = uniquePrefix();
        long id = createClient(prefix, Map.of());

        Resp response = admin(HttpMethod.PUT, "/admin/clients/" + id + "/header-rules", Map.of("rules", List.of(
                Map.of("direction", "REQUEST", "action", "SET", "name", "Host", "value", "evil.example"))));

        assertThat(response.status()).isEqualTo(400);
    }

    // ---------- authentication ----------

    @Test
    void apiKeyClientsRequireAValidKeyForTheirOwnClient() throws Exception {
        String prefix = uniquePrefix();
        String otherPrefix = uniquePrefix();
        stubJson("/secret", 200, "{\"secret\":true}");
        long clientId = createClient(prefix, Map.of("authType", "API_KEY"));
        long otherId = createClient(otherPrefix, Map.of("authType", "API_KEY"));
        waitForRoute(prefix + "/secret");
        waitForRoute(otherPrefix + "/secret");

        String key = extractString(
                admin(HttpMethod.POST, "/admin/clients/" + clientId + "/api-keys", Map.of("label", "test")).body(),
                "key");
        String otherKey = extractString(
                admin(HttpMethod.POST, "/admin/clients/" + otherId + "/api-keys", Map.of("label", "other")).body(),
                "key");

        assertThat(call(prefix + "/secret").status()).isEqualTo(401);
        assertThat(call(prefix + "/secret", "X-API-Key", "gw_wrong").status()).isEqualTo(401);
        assertThat(call(prefix + "/secret", "X-API-Key", otherKey).status()).isEqualTo(403);
        assertThat(call(prefix + "/secret", "X-API-Key", key).status()).isEqualTo(200);
    }

    @Test
    void jwtClientsAcceptOnlyValidUnexpiredTokens() throws Exception {
        String prefix = uniquePrefix();
        stubJson("/me", 200, "{\"me\":true}");
        createClient(prefix, Map.of("authType", "JWT"));
        waitForRoute(prefix + "/me");

        String valid = jwt(JWT_SECRET, Instant.now().plusSeconds(3600));
        String expired = jwt(JWT_SECRET, Instant.now().minusSeconds(3600));
        String wrongSecret = jwt("another-secret-that-is-also-longer-than-32-bytes", Instant.now().plusSeconds(3600));

        assertThat(call(prefix + "/me").status()).isEqualTo(401);
        assertThat(call(prefix + "/me", "Authorization", "Bearer " + expired).status()).isEqualTo(401);
        assertThat(call(prefix + "/me", "Authorization", "Bearer " + wrongSecret).status()).isEqualTo(401);
        assertThat(call(prefix + "/me", "Authorization", "Bearer " + valid).status()).isEqualTo(200);
    }

    private static String jwt(String secret, Instant expiresAt) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("tester")
                .expirationTime(Date.from(expiresAt))
                .build();
        SignedJWT token = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        token.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return token.serialize();
    }

    // ---------- rate limiting ----------

    @Test
    void rateLimitRejectsTheBurstAndSetsRetryAfter() throws Exception {
        String prefix = uniquePrefix();
        stubJson("/ping", 200, "{\"pong\":true}");
        createClient(prefix, Map.of("rateLimitCapacity", 10, "rateLimitRefillPerSec", 1));
        waitForRoute(prefix + "/ping");

        int ok = 0;
        int limited = 0;
        Resp firstLimited = null;
        for (int i = 0; i < 25; i++) {
            Resp response = call(prefix + "/ping");
            if (response.status() == 200) {
                ok++;
            } else if (response.status() == 429) {
                limited++;
                if (firstLimited == null) {
                    firstLimited = response;
                }
            }
        }

        assertThat(ok).isLessThanOrEqualTo(14);
        assertThat(limited).isGreaterThanOrEqualTo(10);
        assertThat(firstLimited).isNotNull();
        assertThat(firstLimited.headers().getFirst("Retry-After")).isNotBlank();
        assertThat(firstLimited.body()).contains("\"status\":429");
    }

    // ---------- cache ----------

    @Test
    void cachesGetResponsesAndHonoursNoCache() throws Exception {
        String prefix = uniquePrefix();
        stubJson("/ready", 200, "{}");
        stubJson("/time", 200, "{\"n\":1}");
        createClient(prefix, Map.of("cacheTtlSeconds", 30));
        waitForRoute(prefix + "/ready");

        Resp first = call(prefix + "/time");
        Resp second = call(prefix + "/time");
        assertThat(first.headers().getFirst("X-Cache")).isEqualTo("MISS");
        assertThat(second.headers().getFirst("X-Cache")).isEqualTo("HIT");
        assertThat(second.body()).isEqualTo(first.body());
        assertThat(upstreamCount("/time")).isEqualTo(1);

        Resp bypass = call(prefix + "/time", "Cache-Control", "no-cache");
        assertThat(bypass.headers().getFirst("X-Cache")).isEqualTo("BYPASS");
        assertThat(upstreamCount("/time")).isEqualTo(2);
    }

    // ---------- circuit breaker ----------

    @Test
    void circuitBreakerOpensAndStopsCallingAFailingUpstream() throws Exception {
        String prefix = uniquePrefix();
        stubJson("/ready", 200, "{}");
        stubJson("/fail", 500, "{\"error\":\"boom\"}");
        createClient(prefix, Map.of("retryAttempts", 0, "fallbackMessage", "Service is resting"));
        waitForRoute(prefix + "/ready");

        Resp last = null;
        for (int i = 0; i < 15; i++) {
            last = call(prefix + "/fail");
        }

        assertThat(last).isNotNull();
        assertThat(last.status()).isEqualTo(503);
        assertThat(last.headers().getFirst("X-Fallback")).isEqualTo("true");
        assertThat(last.body()).contains("Service is resting");
        assertThat(upstreamCount("/fail")).as("calls that reached the failing upstream").isLessThan(15);
    }
}