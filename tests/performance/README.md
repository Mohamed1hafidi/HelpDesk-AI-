# Phase 7 — Performance & Distributed-Systems Evidence

Scripts that demonstrate concepts **13.2 (CDN)**, **13.3 (Caching)**, **13.4 (Rate Limiting)**
and **13.6 (Indexing)**. Everything is free and runs locally.

```text
tests/performance/
├── k6/
│   ├── lib.js           # shared login/register helper
│   ├── smoke.js         # liveness of NGINX + frontend
│   ├── load-tickets.js  # staged load on categories + tickets (JWT)
│   ├── cache-hit.js     # repeated cached category reads
│   └── rate-limit.js    # bursts login to trigger HTTP 429
└── sql/
    └── index-benchmark.sql   # 50k tickets, EXPLAIN ANALYZE before/after
```

## Prerequisites

1. Stack up (Redis is required by Core & Gateway since Phase 7):
   ```powershell
   Copy-Item .env.example .env   # then fill the placeholders
   docker compose --profile core up -d --build
   ```
2. k6 installed natively (`winget install k6 --source winget`) **or** use the container image
   `grafana/k6`.

Docker-based runs (replace `$PWD` with the repo path; on Windows use `host.docker.internal`):

```powershell
docker run --rm -i -v "${PWD}:/scripts" -e BASE_URL=http://host.docker.internal:8080 `
  --add-host host.docker.internal:host-gateway grafana/k6 run /scripts/tests/performance/k6/smoke.js
```

## 13.4 — Rate limiting (Redis token bucket)

Buckets are shared across all gateway instances: `auth` = 5 req/s (burst 10),
`create-ticket` = 2 (burst 5), `ai-diagnostic` = 1 (burst 2), everything else `api` = 20 (burst 40).
Tune them with `RATE_LIMIT_*` env vars.

```powershell
k6 run tests/performance/k6/rate-limit.js
# then confirm the Micrometer counter:
curl.exe -s http://localhost:8081/actuator/prometheus | Select-String gateway_requests_rate_limited
```

Expected: some `429` responses with a `Retry-After: 1` header and a non-zero
`gateway_requests_rate_limited_total{route="auth-api"}` counter.

## 13.3 — Cache-Aside (Redis)

```powershell
k6 run tests/performance/k6/cache-hit.js
# inspect the keys created by @Cacheable(categories)
docker exec omorgl-redis-1 redis-cli -a $env:REDIS_PASSWORD --scan --pattern 'helpdesk:cache:*'
docker exec omorgl-redis-1 redis-cli -a $env:REDIS_PASSWORD get 'helpdesk:cache:categories::true'
```

An admin category create/update triggers `@CacheEvict(allEntries = true)`, so the next read
repopulates the key. The integration test `CategoryCacheIntegrationTest` automates
MISS → HIT → invalidation.

## 13.2 — CDN-like edge cache (NGINX)

```powershell
# pick a built asset, request it twice and compare X-Cache-Status
$asset = (curl.exe -s http://localhost:8080/ | Select-String -Pattern '/_next/static/[^"]+' -AllMatches).Matches[0].Value
curl.exe -sI "http://localhost:8080$asset" | Select-String 'X-Cache-Status|Cache-Control'
curl.exe -sI "http://localhost:8080$asset" | Select-String 'X-Cache-Status'
# /api keeps no-store:
curl.exe -sI http://localhost:8080/api/categories | Select-String 'Cache-Control'
```

First request → `X-Cache-Status: MISS`, second → `HIT`; `/api/*` → `Cache-Control: no-store`.

## 13.6 — Indexing (`EXPLAIN ANALYZE`)

See [`docs/database/index-benchmark.md`](../../docs/database/index-benchmark.md) for measured
results (~100× faster) and the reproduce command. The script is at
[`sql/index-benchmark.sql`](sql/index-benchmark.sql).

## Load test

```powershell
# Raise the shared API bucket first so the limiter does not cap the measurement:
$env:RATE_LIMIT_API_REPLENISH='1000'; $env:RATE_LIMIT_API_BURST='2000'
docker compose --profile core up -d api-gateway
k6 run tests/performance/k6/load-tickets.js
```

`lib.js` auto-registers the k6 user (`k6.perf@helpdesk.local`) if it does not exist.
Override with `USER_EMAIL` / `USER_PASSWORD`.
