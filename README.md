# Resilient API Gateway & Dynamic Client Integration Proxy

![CI](https://github.com/Yug-Shevarkar/resilient-api-gateway/actions/workflows/ci.yml/badge.svg)

A multi-client API gateway built with **Java 21, Spring Boot 4 and Spring Cloud Gateway (WebFlux)**. New client services are onboarded **at runtime through an admin API, with no redeploy**. Each client gets its own authentication, rate limit, timeout, retries, circuit breaker, response cache and header/path transformations.

> **Status:** a portfolio project. It is a single-instance system with automated tests and laptop-scale load tests. See [Limitations](#limitations) for what is deliberately not production-grade.

## Highlights

- **Runtime client onboarding:** clients are stored in PostgreSQL and turned into gateway routes. Creating, updating or deleting a client refreshes routes without a restart.
- **Per-client authentication:** `NONE`, `API_KEY` (keys are shown once and stored as SHA-256 hashes, and a key only works for its own client) or `JWT` (HS256, expiry checked).
- **Distributed rate limiting:** an atomic Redis Lua token bucket per client and caller. It returns `429` with `Retry-After` and `X-RateLimit-*` headers, and fails open if Redis is unavailable.
- **Resilience:** per-client timeouts, GET-only retries with exponential backoff, a Resilience4j circuit breaker per client and a configurable fallback response.
- **Request/response transformation:** upstream path prefix and per-client header rules (set/remove, request and response).
- **Response cache:** Redis cache for GET requests with a per-client TTL. Entries are separated per caller for authenticated clients.
- **Uniform errors:** one JSON error shape with a request id. Upstream failures map to `502` and `504`.
- **Observability:** `X-Request-Id` propagation, JSON access log, Micrometer metrics, Prometheus and a Grafana dashboard.
- **Delivery:** Docker images, a production-style compose stack with HTTPS (Caddy), GitHub Actions CI that runs the test suite and publishes multi-arch images.

## Architecture

```mermaid
flowchart LR
    Client(["Client"]) -->|"HTTPS"| Caddy["Caddy (TLS, blocks /admin)"]
    Caddy --> OBS

    subgraph GW["Gateway (Spring Cloud Gateway, WebFlux)"]
        direction TB
        OBS["Request id, metrics, access log"] --> AUTH["Authentication: API key / JWT"]
        AUTH --> RL["Rate limit: Redis token bucket"]
        RL --> CACHE["Response cache (GET)"]
        CACHE --> RF["Path rewrite, header rules, circuit breaker, retry"]
    end

    RF --> A["Upstream service A"]
    RF --> B["Upstream service B"]
    GW <--> PG[("PostgreSQL: clients, API keys, header rules")]
    GW <--> RD[("Redis: rate-limit buckets, cache")]
    GW -. "metrics (port 8089)" .-> PROM["Prometheus"] --> GRAF["Grafana"]
    Admin(["Admin (SSH tunnel)"]) -->|"X-Admin-Key"| GW
```

### Request flow

1. A request gets an `X-Request-Id` (or keeps a valid incoming one) and the timing starts.
2. The route is matched from the client's path prefix (routes come from the database).
3. **Authentication** runs according to the client's `authType`.
4. **Rate limiting** runs an atomic Lua script in Redis for `client + caller`.
5. The **cache** is checked for GET requests (if the client has a TTL).
6. Route filters apply: prefix stripping, upstream path prefix, header rules, circuit breaker, retry.
7. The response goes back to the caller with metrics recorded and one JSON access-log line written.

### Circuit breaker (per client)

```mermaid
stateDiagram-v2
    [*] --> Closed
    Closed --> Open: failure rate at least 50 percent over the last 10 calls (min 5)
    Open --> HalfOpen: after 10 seconds
    HalfOpen --> Closed: 3 trial calls succeed
    HalfOpen --> Open: trial calls fail
```

While a circuit is open the gateway answers immediately with `503` and the client's fallback message (`X-Fallback: true`) without calling the upstream.

## Tech stack

Java 21 · Spring Boot 4.2 · Spring Cloud Gateway (WebFlux) · Spring Security (JWT validation) · R2DBC + PostgreSQL · Flyway · Reactive Redis · Resilience4j · Micrometer · Prometheus · Grafana · Docker / Docker Compose · Caddy · GitHub Actions · JUnit 5 · Testcontainers · WireMock · k6

## Quick start

### Option A: run the packaged stack with Docker

Needs Docker. On Windows use Git Bash or WSL for the `bash` line.

```bash
git clone https://github.com/Yug-Shevarkar/resilient-api-gateway.git
cd resilient-api-gateway
cp deploy/prod.env.example .env.prod
# Edit .env.prod: set strong random secrets (ADMIN_API_KEY at least 16 chars, JWT_SECRET at least 32),
# DOMAIN=localhost and IMAGE_PREFIX=ghcr.io/yug-shevarkar/resilient
docker compose -f docker-compose.prod.yml --env-file .env.prod up -d
ADMIN_API_KEY=<the key from .env.prod> bash deploy/seed-demo.sh
curl -k https://localhost/a/hello
```

The admin API is only reachable on `127.0.0.1:8080` of the Docker host; the reverse proxy returns `403` for `/admin` on the public port. The `prod` profile refuses to start with the development default secrets.

### Option B: run from source (development)

```bash
docker compose up -d                       # PostgreSQL and Redis
mvn -f service-a/pom.xml spring-boot:run   # dummy upstream on :8081
mvn -f service-b/pom.xml spring-boot:run   # dummy upstream on :8082
cd gateway && ./mvnw spring-boot:run       # gateway on :8080, metrics on :8089
```

Development defaults: admin key `change-me-admin-key` (development only). Database migrations seed two example clients, `/a` and `/b`.

Optional monitoring stack (Prometheus on :9090, Grafana on :3000 with a provisioned dashboard):

```bash
docker compose -f docker-compose.yml -f docker-compose.monitoring.yml up -d
```

## Admin API

All admin calls need the header `X-Admin-Key`.

| Endpoint | Purpose |
|---|---|
| `/admin/clients` | create, list, read, update and delete clients |
| `POST/GET /admin/clients/{id}/api-keys` | create (key shown once) and list API keys |
| `DELETE /admin/api-keys/{id}` | revoke an API key |
| `GET/PUT /admin/clients/{id}/header-rules` | read or replace a client's header rules |
| `GET /admin/circuit-breakers` | circuit breaker states |

```bash
# 1. Onboard a client
curl -X POST http://localhost:8080/admin/clients \
  -H "X-Admin-Key: change-me-admin-key" -H "Content-Type: application/json" \
  -d '{"name":"orders","pathPrefix":"/orders","baseUrl":"http://localhost:8081","authType":"API_KEY","rateLimitCapacity":20,"rateLimitRefillPerSec":10,"cacheTtlSeconds":30,"fallbackMessage":"Orders are temporarily unavailable"}'

# 2. Issue an API key (the plain key is only returned here)
curl -X POST http://localhost:8080/admin/clients/<id>/api-keys \
  -H "X-Admin-Key: change-me-admin-key" -H "Content-Type: application/json" -d '{"label":"mobile-app"}'

# 3. Call the upstream through the gateway
curl http://localhost:8080/orders/hello -H "X-API-Key: gw_..."
```

### Per-client configuration

| Field | Meaning | Default |
|---|---|---|
| `name`, `pathPrefix`, `baseUrl` | identity, public path, upstream origin (no path in `baseUrl`) | required |
| `timeoutMs` | upstream response timeout (100 to 120000) | 5000 |
| `authType` | `NONE`, `API_KEY` or `JWT` | `NONE` |
| `rateLimitCapacity`, `rateLimitRefillPerSec` | token bucket size and refill rate | 20 / 10 |
| `circuitBreakerEnabled` | per-client circuit breaker | true |
| `retryAttempts` | GET retries on 500/502/504 (0 to 5) | 2 |
| `fallbackMessage` | message in the 503 fallback | generic text |
| `upstreamPathPrefix` | prefix added to the upstream path | none |
| `cacheTtlSeconds` | Redis cache TTL for GET (0 disables) | 0 |

## Resilience behavior

- **Timeouts:** per-client response timeout; a gateway timeout maps to `504`.
- **Retries:** GET only, on 500/502/504, backoff 100 ms doubling up to 1 s. Non-idempotent methods are never retried.
- **Circuit breaker:** count-based window of 10 calls, at least 5 calls, 50% failure threshold, 10 s open, 3 half-open trial calls. It wraps the retries, so a retry storm cannot hide a failing upstream.
- **Failure responses:** open circuit or upstream error returns `503` with the fallback message; an unreachable upstream without a breaker returns `502`.
- **Redis down:** rate limiting and caching fail open (requests are served). See [Limitations](#limitations).

## Observability

- `X-Request-Id` is accepted (if valid) or generated, forwarded upstream, returned to the caller and included in every error body and access-log line.
- Metrics (Prometheus, served on a separate management port 8089, not public):
  - `gateway_requests_seconds` (timer with histogram) tagged by `clientId`, `method`, `status`, `cache`, `fallback`
  - `gateway_circuitbreaker_state{name}` and `gateway_circuitbreaker_failure_rate{name}`
  - standard JVM metrics
- Provisioned Grafana dashboard: request rate, 5xx rate, p95 latency, 429s, cache outcomes, fallbacks, circuit state, heap.

![Failure demo](docs/images/failure-demo.png)

*The dashboard during a live upstream outage: fallbacks start, the circuit opens, and service recovers after the upstream returns.*

## Performance

Load-test method and measured results are in [docs/benchmarks.md](docs/benchmarks.md). They come from k6 scripts in [`load-tests/`](load-tests) on a single laptop with the gateway, k6, PostgreSQL, Redis and the dummy upstream sharing the same machine, so treat them as **relative numbers and gateway overhead**, not production capacity.

## Testing and CI

- Unit tests for the error writer, request-id/metrics filter, client validation, error mapping and the secrets guard.
- Integration tests start the whole gateway against real **PostgreSQL and Redis containers (Testcontainers)** and a **WireMock** upstream. They cover routing, runtime route deletion, path rewrite, header rules, API-key and JWT authentication, rate limiting, caching and the circuit breaker.
- GitHub Actions runs `mvn verify` on every push and pull request, and publishes multi-arch (amd64/arm64) images to GitHub Container Registry on pushes to `main`.

```bash
mvn verify          # needs Docker for the integration tests
```

## Security notes

- Admin API protected by a static key (constant-time comparison); in the Docker deployment it is not exposed on the public port.
- API keys are random, shown once and stored only as SHA-256 hashes; JWTs are validated for signature and expiry.
- The `prod` profile fails fast on weak or default secrets. Secrets come from the environment, never from the repository.
- Containers run as a non-root user; Postgres and Redis are not published to the host.

## Design decisions

- **WebFlux and R2DBC:** a proxy is I/O-bound, so a non-blocking stack keeps the whole request path reactive.
- **Routes in the database:** onboarding a client is a data change plus a route refresh, not a deployment.
- **Redis Lua for rate limiting:** the read-modify-write of the token bucket happens atomically in one round trip and uses Redis time, so gateway clocks do not matter.
- **Fail-open limiter:** availability of upstream APIs matters more here than strict limiting during a Redis outage. The trade-off is documented below.
- **Circuit breaker outside, retry inside:** retries count towards the breaker's failure rate.
- **Cache keys include the caller** for authenticated clients, so one caller's data is never served to another.

## Limitations

This is a portfolio project, not a hardened product.

- **Single instance.** Route refresh events are in-process, so with several gateway instances the others would not see a route change until restart. Multi-instance refresh (for example Redis pub/sub) is not implemented.
- **Rate limiting of `NONE` clients is per remote IP**, so behind a reverse proxy all callers share one bucket (API-key and JWT clients are unaffected). Trusting `X-Forwarded-For` is future work.
- **Redis outage:** requests keep working (fail-open), but each request waits for the Redis timeout (300 ms) first, so latency degrades.
- **API-key authentication does a database lookup per request** (no key cache).
- **JWT:** HS256 with one shared secret; no JWKS or key rotation.
- **Admin API:** one static key; no roles, audit log or UI.
- **Cache:** GET 200 JSON/text up to 256 KB, TTL only (no purge API), ignores `Vary`.
- No distributed tracing, no TLS between internal components, no automated deployment (images are published, the server pulls manually), no database backups.
- Load tests ran on one laptop; see `docs/benchmarks.md` for the setup.

## Future work

JWKS/OIDC validation, an API-key cache with revocation, trusting forwarded headers behind a proxy, a breaker around Redis, multi-instance route refresh, OpenTelemetry tracing, role-based admin access and an admin UI.

## Project structure

```
gateway/             Spring Cloud Gateway application
  src/main/java/com/yug/gateway/
    admin/           admin REST controllers
    client/          client and header-rule entities, services, validation
    config/          security, JWT, secrets guard
    exception/       standard JSON error handling
    filter/          rate limiter, response cache
    observability/   request id, metrics, circuit breaker gauges
    resilience/      circuit breaker config, fallback endpoint
    route/           database-backed route definitions
    security/        API key and JWT authentication, admin key filter
  src/main/resources/db/migration/   Flyway migrations (V1 to V5)
service-a/, service-b/   dummy upstream services used for demos and tests
deploy/              Dockerfile, Caddyfile, seed script, env example
monitoring/          Prometheus config and Grafana dashboard
load-tests/          k6 scripts and recorded results
docs/                benchmarks and screenshots
docker-compose.yml, docker-compose.prod.yml, docker-compose.monitoring.yml
```