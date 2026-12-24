# Benchmarks

Generated on 2026-12-24 from the k6 output files in load-tests/results.

## Setup

- Machine: Intel(R) Core(TM) i5-8265U CPU @ 1.60GHz, 4 cores / 8 threads, 7.9 GB RAM (Windows laptop)
- Tool: k6.exe v2.4.0 (commit/dd9395906d, go1.26.11, windows/amd64)
- Gateway: single instance run from the jar (-Xms512m -Xmx512m), access log disabled
- Gateway, k6, PostgreSQL, Redis, Prometheus/Grafana and the dummy upstream (service-a) all ran on the same machine
- Steady load: 50 virtual users for 30 s after a 15 s warm-up run
- Upstream: service-a /hello (trivial JSON), clients with a very high rate limit unless stated

Because everything shares one machine, these numbers show relative behaviour and gateway overhead, not production capacity.

## Throughput and latency

| Scenario | Requests/s | Avg | Median | p95 | p99 | Max | Failed |
|---|---|---|---|---|---|---|---|
| Direct to service-a (baseline) | 9928.906225 | 4.3ms | 3ms | 11.49ms | 25.85ms | 183.69ms | 0.00% |
| Through gateway, no auth | 814.060977 | 60.98ms | 55.16ms | 93.31ms | 126.66ms | 294.85ms | 0.00% |
| Through gateway, API-key auth | 538.845324 | 91.91ms | 85.19ms | 126.37ms | 164.28ms | 416.28ms | 0.00% |
| Through gateway, Redis cache (hits) | 1087.74295 | 45.71ms | 43.42ms | 64.61ms | 97.98ms | 377.6ms | 0.00% |
| Through gateway, Redis stopped (fail-open) | not run or not parsed | | | | | | |

## Rate limiter accuracy

A client limited to 50 requests/s (burst 50) was hit with 200 requests/s for 20 s.

- Allowed: 1048, rejected with 429: 2952
- Theoretical maximum: burst 50 + 50/s x 20 s = 1050
- Allowed was 99.8% of that maximum

## Failure demo (upstream stopped and restarted)

Constant 40 requests/s for 150 s; service-a was stopped for about 50 s in the middle.

- 200 responses: 6000
- 503 fallback responses: 
- other responses: 
- latency of 200 responses: median 5.08ms, p95 5.75ms, max 26.84ms

Raw k6 output is in load-tests/results.
