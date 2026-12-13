# PROJECT_MAP.md — HelpDesk AI

> **Document d'architecture vivant obligatoire.**  
> Avant de modifier ou créer un composant, inspecter ce fichier puis le mettre à jour à chaque évolution d'architecture.  
> **Phase actuelle :** Phase 11 terminée (validation finale automatisée, preuves backend/frontend/IA/Kubernetes et runbook de démonstration).

---

## 1. Structure actuelle du dépôt

```text
helpdesk-ai/
├── docs/
│   ├── architecture/
│   │   └── overview.md                   # Architecture système, microservices, déploiement, CI/CD, Réel vs Simulé
│   ├── database/
│   │   ├── database-design.md            # ER diagram, ownership, machine à états, index, réplication/sharding
│   │   └── replication-sharding.md       # Phase 8 : streaming replication, routage read-only, sharding & consistent hashing
│   ├── distributed-systems/
│   │   └── distributed-systems-matrix.md # Flux RabbitMQ + matrice des 13 concepts (13.1 à 13.13)
│   ├── monitoring/
│   │   └── observability.md              # Phase 9 : métriques, logs, traces, dashboards et procédure de vérification
│   ├── ai-agents/
│   │   └── ai-mcp-a2a-architecture.md    # Workflow LangGraph, Ollama, MCP Server, protocole A2A
│   ├── kb/
│   │   ├── database-pool-troubleshooting.md   # Base de connaissances locale (outil MCP search_knowledge_base)
│   │   └── network-vpn-troubleshooting.md
│   └── devops/
│       ├── workshops-mapping.md          # Cartographie des 7 ateliers (Dr. BOUKIL) + stratégie 16 Go RAM
│       ├── docker-guide.md               # Guide opérationnel Docker & Compose (Ateliers 4 & 5)
│       ├── phase10-kubernetes.md         # Phase 10 : Kubernetes Minikube, CI/CD, smoke tests et incidents corrigés
│       └── phase11-final-validation.md   # Phase 11 : matrice de validation, script final et runbook de démonstration
├── infrastructure/
│   ├── kubernetes/                       # Phase 10 : namespace, config, PostgreSQL, services, Ingress, HPA, kustomization
│   ├── jenkins/                          # Phase 10 : image Jenkins locale (Maven, Node, Python, kubectl, Docker CLI)
│   ├── nginx/
│   │   └── nginx.conf                    # Reverse proxy :8080 + cache CDN-like (X-Cache-Status, no-store sur /api)
│   ├── monitoring/
│   │   ├── prometheus/prometheus.yml      # Scrapes actuator Prometheus + /metrics Python
│   │   ├── loki/loki-config.yml           # Loki single-binary, stockage TSDB local
│   │   ├── tempo/tempo.yml                # Tempo single-binary, stockage local + récepteurs OTLP
│   │   ├── otel-collector/config.yml      # OTLP receiver -> batch -> Tempo
│   │   ├── alloy/config.alloy             # Logs Docker -> Loki
│   │   └── grafana/                       # Datasources, provider et dashboard provisionnés
│   └── postgres/
│       ├── init-schemas.sh               # Schémas isolés, rôles least-privilege + rôle réplication WAL
│       ├── replica-entrypoint.sh         # pg_basebackup + standby.signal/.pgpass (Phase 8)
│       └── shard-init.sql                # Schéma helpdesk_shard sur shard-0 / shard-1 (Phase 8)
├── .github/
│   └── workflows/
│       ├── ci.yml                        # Phase 10 : tests, GHCR, Minikube éphémère, @smoke, diagnostics
│       ├── frontend-ci.yml               # Pipeline CI Next.js (Atelier 3)
│       └── ai-platform-ci.yml            # Pipeline CI pytest ai-platform (Phase 6)
├── frontend/
│   └── nextjs-app/                       # Interface Next.js App Router + TypeScript + Tests node:test
├── services/
│   ├── api-gateway/                      # Spring Cloud Gateway (routage /api/**, X-Correlation-ID, Rate Limiting Redis, metrics Prometheus, Dockerfile)
│   ├── helpdesk-core/                    # Spring Boot (JWT, RBAC, Tickets, Outbox, Idempotence, Resilience4j, Cache-Aside Redis, endpoints internes IA)
│   ├── notification-service/             # Spring Boot (RabbitMQ DLQ, Mailpit, Idempotence, Flyway)
│   └── ai-platform/                      # FastAPI (Python 3.12), LangGraph, agents A2A, MCP read-only, Ollama, consumer RabbitMQ
├── tests/
│   ├── performance/                      # k6 (smoke, load, cache, rate-limit) + benchmark PostgreSQL EXPLAIN ANALYZE
│   ├── distributed/                      # Phase 8 : démo réplication PowerShell + script consistent hashing
│   ├── observability/                    # Phase 9 : démo métriques/logs/traces + datasources Grafana
│   ├── kubernetes/                       # Phase 10 : deploy.ps1, smoke.ps1, teardown.ps1
│   ├── acceptance/                       # Phase 10 : module Cucumber autonome (smoke.feature, SmokeSteps)
│   └── validation/                       # Phase 11 : final-validation.ps1 (tests, config, K8s, smoke)
├── Jenkinsfile                           # Phase 10 : pipeline Jenkins local (tests, builds, smoke conditionnel)
├── compose.yaml                          # Orchestration locale par profils (infra, core, ai, db-dist, observability, ci)
├── .dockerignore                         # Exclusions contexte Docker (Atelier 5)
├── .env.example                          # Variables d'environnement locales (placeholders uniquement)
├── .gitignore                            # Exclusions Git multi-stack + secrets (Atelier 1 & 5)
├── PROJECT_MAP.md                        # Ce fichier
└── README.md                             # Documentation principale du projet
```

### Composants de validation (Phase 11)
- `tests/validation/final-validation.ps1` : contrôle unique backend, frontend, IA, configuration, Kubernetes et smoke.
- `docs/devops/phase11-final-validation.md` : matrice de preuves, limites et runbook de démonstration.
- Les composants Phase 10 (`infrastructure/kubernetes/`, `infrastructure/jenkins/`, `.github/workflows/ci.yml`, `tests/kubernetes/`, `tests/acceptance/`) restent validés localement.

---

## 2. Services et Responsabilités

| Service | Technologie cible | Statut | Responsabilités | Dépendances |
|---|---|---|---|---|
| `frontend/nextjs-app` | Next.js 15 (App Router, TS, Tailwind) | **Implémenté (Phase 3)** | Login/Register, dashboards par rôle (`EMPLOYEE`, `TECHNICIAN`, `ADMIN`), création/suivi/réouverture tickets, tests `node --test` | `helpdesk-core` (puis `api-gateway` via NGINX) |
| `services/api-gateway` | Java 21, Spring Cloud Gateway, Redis | **Implémenté (Phases 4 & 7)** | Routage `/api/**`, `X-Correlation-ID`, Rate Limiting Redis par route (`429` + `Retry-After`), métrique Prometheus, health probes | `helpdesk-core`, Redis |
| `services/helpdesk-core` | Java 21, Spring Boot 3.5.16, JPA, Flyway, Resilience4j, Redis Cache, JDBC routing | **Implémenté (Phases 2, 5, 7 & 8)** | Users, Auth JWT/Refresh, RBAC, Tickets, Machine à états, Outbox Relay, `Idempotency-Key`, CircuitBreaker `aiPlatform`, Cache-Aside catégories (TTL 10 min + invalidation), routage transactions read-only vers réplica, sharding `ticket_history`/`ai_agent_executions` + consistent hashing, OpenAPI, JUnit 5 + Testcontainers (Postgres & Redis) + Cucumber `@api` | PostgreSQL (`helpdesk_core`), RabbitMQ (`helpdesk.events`), Redis |
| `services/notification-service` | Java 21, Spring Boot 3.5.16, AMQP, Mail | **Implémenté (Phase 5)** | Consommation idempotente (`processed_events`), notifications in-app, simulation e-mail locale (Mailpit), retries & DLQ (`notification.dlq`) | RabbitMQ, PostgreSQL (`notifications`), Mailpit |
| `services/ai-platform` | Python 3.12, FastAPI, LangGraph, MCP, A2A | **Implémenté (Phase 6)** | Orchestration asynchrone, Triage/Assignment/Diagnostic Agents (A2A), Serveur MCP read-only, abstraction Ollama (`qwen2.5:3b`), validation déterministe côté cœur via `/internal/ai/**` | RabbitMQ (`ai.triage.queue`, `ai.diagnostic.queue`), Ollama, PostgreSQL (`ai_platform`), `helpdesk-core` (REST interne) |

---

## 3. Propriété des données (*Database Ownership*)

| Schéma PostgreSQL | Propriétaire exclusif | Entités principales |
|---|---|---|
| `helpdesk_core` | `helpdesk-core` | `users`, `categories`, `tickets`, `comments`, `ticket_history`, `technician_skills`, `refresh_tokens`, `idempotency_records`, `outbox_events` |
| `notifications` | `notification-service` | `notifications`, `processed_events` |
| `ai_platform` | `ai-platform` | `ai_agent_executions`, `agent_execution_steps`, `processed_events` |

Voir le diagramme ER complet et la machine à états dans [database-design.md](docs/database/database-design.md).

---

## 4. Contrat d'API (Cible Phase 2+)

| Domaine | Préfixe | Rôles autorisés | Notes |
|---|---|---|---|
| Auth | `/api/auth/**` | Public (`login`, `refresh`, `logout`) | Rate-limité au Gateway |
| Tickets | `/api/tickets/**` | `EMPLOYEE` (siens), `TECHNICIAN` (assignés), `ADMIN` (tous) | `Idempotency-Key` sur création ; réouverture via `POST /api/tickets/{id}/reopen` |
| Catégories | `/api/categories/**` | Lecture authentifiée ; écriture `ADMIN` | Caché dans Redis + invalidation |
| Techniciens & Compétences | `/api/technicians/**` | `TECHNICIAN` (profil), `ADMIN` (gestion) | Charge calculée de façon déterministe |
| Diagnostics & Stats | `/api/diagnostics/**`, `/api/admin/**` | `TECHNICIAN` / `ADMIN` | Historique IA consultable par `ADMIN` |
| Endpoints internes IA | `/internal/ai/**` | Service-to-service (token interne) | Validation stricte avant mise à jour DB |
| Santé & Métriques | `/actuator/health/**`, `/actuator/prometheus` | Interne / K8s probes | `liveness` & `readiness` distincts |

---

## 5. Événements RabbitMQ (Phase 5+ — implémenté)

- **Exchange principal** : `helpdesk.events` (`topic`, durable)
- **Dead Letter Exchange** : `helpdesk.dlx` → queues `*.dlq`
- **Queues** : `ai.triage.queue` (bind `ticket.created`), `ai.diagnostic.queue` (bind `ai.diagnostic.requested`), `notification.queue` (bind `ticket.*`), DLQ `ai.triage.dlq` / `notification.dlq`
- **Routing keys** :
  - `ticket.created` (émis via Transactional Outbox → consommé par `ai-platform`)
  - `ticket.updated`, `ticket.assigned`, `ticket.resolved` (consommés par `notification-service`)
  - `ai.diagnostic.requested` (consommé par `ai-platform`)
  - `ai.execution.failed`, `notification.requested` (réservés/cibles)

---

## 6. Agents IA, MCP et A2A (Phase 6 — implémenté)

- **Agents A2A** (chacun avec sa *Agent Card* `/.well-known/agent.json`) : `Triage Agent`, `Assignment Agent`, `Diagnostic Agent`.
- **Outils MCP (read-only)** : `get_service_health`, `get_kubernetes_pods`, `get_recent_logs`, `search_similar_tickets`, `get_ticket_history`, `search_knowledge_base`.
- Détails complets : [ai-mcp-a2a-architecture.md](docs/ai-agents/ai-mcp-a2a-architecture.md).

---

## 7. Infrastructure, CI/CD et Observabilité (Phases 4, 9, 10)

- **Docker** : images multi-stage non-root (`UID 10001`), `compose.yaml` piloté par profils (`infra`, `core`, `ai`, `db-dist`, `observability`, `ci`).
- **Kubernetes** : Minikube local (`Namespace`, `StatefulSet` PostgreSQL + PVC, `Deployment` + `initContainer` + probes + `RollingUpdate` + `securityContext`, Ingress NGINX, HPA).
- **CI/CD** : Jenkins local + GitHub Actions (`.github/workflows/ci.yml` aligné Ateliers 3, 6 et 7).
- **Observabilité (Phase 9)** : Prometheus (:9090) scrape actuator/`/metrics` ; OTel Collector (:4317/:4318) → Tempo (:3200) pour les traces ; Alloy (socket Docker) → Loki (:3100) pour les logs ; Grafana (:3001) provisionne les datasources, le dashboard et l'alerting reste hors périmètre.

---

## 8. Cache, Rate Limiting, CDN et Indexation (Phase 7 — implémenté)

- **13.3 Cache-Aside (Redis)** : `CategoryService.listCategories` est `@Cacheable("categories")` (TTL 10 min, clé `helpdesk:cache:categories::<activeOnly>`) ; toute création/mise à jour déclenche `@CacheEvict(allEntries = true)`. Un `CacheErrorHandler` dégrade vers PostgreSQL si Redis est indisponible. Test Testcontainers : MISS → HIT → invalidation.
- **13.4 Rate Limiting distribué** : Spring Cloud Gateway + `RedisRateLimiter` (token bucket partagé entre instances). Limites par route : `auth` 5 req/s (burst 10), `POST /api/tickets` 2 (burst 5), `POST /api/tickets/{id}/diagnostic` 1 (burst 2), reste de `/api/**` 20 (burst 40). Réponse `429` + `Retry-After: 1` + métrique `gateway_requests_rate_limited{route=...}` sur `/actuator/prometheus`. Clé = IP (`X-Forwarded-For` sinon remote), surchargeable par `RATE_LIMIT_*`.
- **13.2 CDN-like (NGINX)** : `proxy_cache` sur `/_next/static/` (30 min) et assets statiques (10 min) avec `X-Cache-Status: MISS/HIT`, stale-while-revalidate et cache lock ; `/api/**` reste `Cache-Control: no-store`.
- **13.6 Indexation** : benchmark 50 000 tickets via `EXPLAIN ANALYZE` ; `(status, created_at DESC)` fait passer la requête de **5,581 ms** à **0,056 ms** (~100×), index partiel Outbox **4,216 ms → 0,047 ms**. Script `tests/performance/sql/index-benchmark.sql`, résultats `docs/database/index-benchmark.md`.
- **k6** : `tests/performance/k6/` (`smoke`, `load-tickets`, `cache-hit`, `rate-limit`) ; instructions dans `tests/performance/README.md`.

---

## 9. Réplication, Sharding & Consistent Hashing (Phase 8 — implémenté)

- **13.7 Réplication streaming** : `postgres` (primary) + `postgres-replica` (`pg_basebackup -R`, `.pgpass`) sous profil `db-dist`. `ReplicationRoutingDataSource` route les transactions `@Transactional(readOnly = true)` vers `replica` et les écritures vers `primary`, sélection effectuée après le flag Spring grâce à `LazyConnectionDataSourceProxy`. Démo : `tests/distributed/replication-demo.ps1` (streaming, lag, read-after-write).
- **13.8 Sharding** : `ShardRouter` + `ShardedStore` répartissent `helpdesk_shard.ticket_history` et `ai_agent_executions` sur `shard-0`/`shard-1` selon `ticket_id`. Endpoints `/internal/shards/*` ; `stats()` expose les comptes par shard. Activation `SHARDING_ENABLED=true`.
- **13.9 Consistent Hashing** : anneau SHA-256 + 100 virtual nodes (`ConsistentHashRing`). Sur 10 000 clés, ajout d'un 3e shard déplace **35,11 %** des clés contre **65,94 %** en `hash % N` (1,88× moins). Script `tests/distributed/consistent-hashing-rebalance.py`.
- **Tests** : `ConsistentHashRingTest`, `ReplicationRoutingDataSourceTest`, `ShardRouterIntegrationTest` (2 conteneurs PostgreSQL) ; suite helpdesk-core **37/37**. Détails : [replication-sharding.md](docs/database/replication-sharding.md).

---

## 10. Observabilité (Phase 9 — implémenté)

- **Métriques** : `micrometer-registry-prometheus` pour core/gateway/notification (tag `application`), `prometheus-client` + `prometheus-fastapi-instrumentator` pour ai-platform. Prometheus scrape toutes les 15 s ; dashboard `HelpDesk AI - Observability Overview` (RPS, 5xx, p95, 429, heap JVM, IA, logs, traces).
- **Traces** : `micrometer-tracing-bridge-otel` + `opentelemetry-exporter-otlp` (Java) et OpenTelemetry SDK FastAPI/HTTPX (Python) envoient en OTLP HTTP au collector, qui exporte vers Tempo. Propagation W3C validée gateway → core ; service Python `ai-platform` visible dans Tempo.
- **Logs** : Alloy lit `/var/lib/docker.sock` (profil observability) et pousse les logs de tous les conteneurs vers Loki (`job="docker"`).
- **Vérification** : `tests/observability/observability-demo.ps1` démarre backend + stack, génère du trafic, puis vérifie cibles Prometheus, propagation Tempo, logs Loki, datasources et dashboard Grafana.
- **Preuves** : 3/3 cibles backend `up` + `ai-platform` `up` ; 200 traces Tempo, trace propagée `api-gateway`/`helpdesk-core`, trace IA `GET /api/ai/mcp/tools` ; datasources Prometheus/Loki `OK`, Tempo configuré ; tests core 37/37, gateway 7/7, notification 3/3, ai-platform 8/8. Détails : [observability.md](docs/monitoring/observability.md).

---

## 11. Kubernetes & CI/CD (Phase 10 — implémenté)

- **Cluster** : Minikube local (driver Docker, ~5 Go RAM), namespace `helpdesk-ai`, Ingress NGINX `helpdesk.local` et Metrics Server.
- **Manifests** : `infrastructure/kubernetes/` rend 25 objets via `kubectl apply -k` — `ConfigMap`, `Secret` impératif, `StatefulSet` PostgreSQL + PVC 2 Gi, PVC Redis/RabbitMQ 1 Gi, Deployments applicatifs, Services, Ingress et HPA (core/gateway 2–4, CPU 70 %).
- **Fiabilité** : `initContainer` d'attente des dépendances, startup/readiness/liveness probes, `RollingUpdate` et `securityContext` non-root (`UID 10001`).
- **Scripts locaux** : `tests/kubernetes/deploy.ps1` (build + `minikube image load` + secrets + apply + rollouts), `smoke.ps1` (port-forward Ingress + Cucumber), `teardown.ps1`.
- **Tests d'acceptation** : module `tests/acceptance/` (Cucumber `@smoke`) vérifiant frontend `200`, core `UP` et refus `400/401` d'un login invalide via l'Ingress.
- **Jenkins local** : `Jenkinsfile` + image `infrastructure/jenkins/` (profil Compose `ci`) exécutant tests backend/frontend/IA, builds et smoke conditionnel (`SMOKE_BASE_URL`).
- **GitHub Actions** : `.github/workflows/ci.yml` — matrice backend, frontend, ai-platform, publication GHCR (`sha-<commit>`, semver, `latest`), déploiement Minikube éphémère sur `main`/tags, `@smoke` et diagnostic automatique.
- **Preuves** : tous les rollouts terminés, pods applicatifs prêts, HPA alimenté par Metrics Server, scénario `@smoke` réussi (1/1), `docker compose --profile ci config --quiet` valide. Détails et incidents corrigés (CRLF, ports Spring, HTTP/2) : [phase10-kubernetes.md](docs/devops/phase10-kubernetes.md).

---

## 12. Validation finale & démonstration (Phase 11 — implémenté)

- **Script unique** : `tests/validation/final-validation.ps1` exécute les tests Maven (`helpdesk-core`, `api-gateway`, `notification-service`), les contrôles Next.js (`ci`, `check`, `typecheck`, `test`, `build`), `pytest`, la validation Kustomize/Compose, les pods/rollouts/HPA et le smoke Kubernetes. Options `-SkipBackend`, `-SkipFrontend`, `-SkipAi`, `-SkipConfig`, `-SkipKubernetes`, `-SkipSmoke`.
- **Preuves** : core **37/37**, gateway **7/7**, notification **3/3**, frontend **4/4**, ai-platform **8/8**, build Next.js réussi, **25 objets** Kustomize, Compose valide, tous les pods prêts, HPA `helpdesk-core`/`api-gateway` alimentés et `@smoke` **1/1**.
- **Démonstration** : runbook Compose (`core` + `observability`) et Minikube, parcours RBAC/tickets/IA/notifications/observabilité, checklist de soutenance et limites connues.
- **Limites** : Jenkins/GitHub Actions non rejoués par le script local, cluster Minikube mono-nœud, IA `mock` dans Kubernetes, audit npm avec 2 vulnérabilités transitives.
- Détails : [phase11-final-validation.md](docs/devops/phase11-final-validation.md).
