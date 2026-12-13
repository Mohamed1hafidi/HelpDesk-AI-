# HelpDesk AI — Intelligent Incident Management Platform

> Plateforme IT HelpDesk intelligente combinant microservices Java 21 / Spring Boot, Next.js, agents IA locaux (LangGraph, Ollama, MCP, A2A), systèmes distribués, observabilité et chaîne DevOps complète — **100 % gratuite et exécutable localement**.

<!-- Badge CI à activer lors de la publication sur GitHub (Atelier 6) -->
<!-- ![CI](https://github.com/<utilisateur>/helpdesk-ai/actions/workflows/ci.yml/badge.svg) -->

---

## 1. Objectifs du projet

1. Fournir un HelpDesk complet et sécurisé avec gestion des rôles (**`EMPLOYEE`**, **`TECHNICIAN`**, **`ADMIN`**), machine à états stricte des tickets, historique d'audit et validation métier déterministe.
2. Intégrer **3 agents IA spécialisés** (*Triage*, *Assignment*, *Diagnostic*) fonctionnant **100 % en local** via **Ollama** (`qwen2.5:3b` sur CPU), collaborant via le **protocole A2A** et consultant des outils en lecture seule via un **serveur MCP**.
3. Garantir que la plateforme reste **pleinement utilisable même lorsque l'IA est indisponible** (RabbitMQ asynchrone, Transactional Outbox, Circuit Breakers Resilience4j, revue humaine).
4. Démontrer de manière transparente les concepts clés des **systèmes distribués** (Load Balancing, cache CDN-like, Redis Cache-Aside, Rate Limiting distribué, HPA, Indexation PostgreSQL, Réplication, Sharding, Consistent Hashing, Eventual Consistency, DLQ, Idempotence, Observabilité).
5. Aligner intégralement les livrables sur les **7 ateliers DevOps (Dr. BOUKIL)** : Git, Git Flow & SemVer, GitHub Actions & Jenkins local, Docker multi-stage & Compose, tests Cucumber/Selenium, et déploiement Kubernetes sur Minikube.

---

## 2. Contrainte financière & matérielle

- **Coût : 0 € obligatoire** — Aucune API payante, aucun cloud payant, aucune carte bancaire requise.
- **Cible matérielle** : ordinateur portable **16 Go RAM / Intel Core i5 / iGPU / 512 Go SSD** sous Windows + WSL2.
- **Exécution par profils** : les composants sont démarrés par sous-ensembles (`infra`, `core`, `ai`, `db-dist`, `observability`, `ci`) pour ne jamais saturer la RAM.

---

## 3. Architecture & Documentation

- **Carte vivante du projet** : [PROJECT_MAP.md](PROJECT_MAP.md)
- **Architecture système, microservices & Réel vs Simulé** : [docs/architecture/overview.md](docs/architecture/overview.md)
- **Conception base de données, ER & machine à états** : [docs/database/database-design.md](docs/database/database-design.md)
- **Agents IA, MCP & A2A** : [docs/ai-agents/ai-mcp-a2a-architecture.md](docs/ai-agents/ai-mcp-a2a-architecture.md)
- **Systèmes distribués (13 concepts)** : [docs/distributed-systems/distributed-systems-matrix.md](docs/distributed-systems/distributed-systems-matrix.md)
- **Mapping des 7 ateliers DevOps & budget RAM** : [docs/devops/workshops-mapping.md](docs/devops/workshops-mapping.md)
- **Kubernetes Minikube & CI/CD (Phase 10)** : [docs/devops/phase10-kubernetes.md](docs/devops/phase10-kubernetes.md)
- **Validation finale & démonstration (Phase 11)** : [docs/devops/phase11-final-validation.md](docs/devops/phase11-final-validation.md)

---

## 4. Stack technologique retenue

| Couche | Technologies |
|---|---|
| **Backend & Gateway** | Java 21, Spring Boot 3, Spring Cloud Gateway, Spring Data JPA, Resilience4j |
| **Frontend** | Next.js (App Router, TypeScript), NGINX (reverse proxy + cache statique local) |
| **Données & Messaging** | PostgreSQL 16, Redis 7, RabbitMQ 3.13, Mailpit (simulation SMTP locale) |
| **IA locale & Protocoles** | Python 3.12, FastAPI, LangGraph, Ollama (`qwen2.5:3b`), `mcp` SDK, `a2a-sdk` |
| **Tests** | JUnit 5, Mockito, Testcontainers, Cucumber (Gherkin FR), Selenium WebDriver, k6 |
| **Observabilité** | Prometheus, Grafana, Loki, OpenTelemetry, Grafana Tempo |
| **DevOps & Orchestration** | Git (Git Flow), Docker & Docker Compose, Minikube (Kubernetes), Jenkins local, GitHub Actions, Trivy |

---

## 5. Feuille de route et état d'avancement

- [x] **Phase 0** — Audit environnement & analyse des 7 ateliers DevOps
- [x] **Phase 1** — Architecture, conception DB, documentation, Git Flow (`main` / `develop`)
- [x] **Phase 2** — `helpdesk-core` (Auth JWT/RBAC, CRUD, validation, tests JUnit 5 & Cucumber API)
- [x] **Phase 3** — Frontend Next.js & tests unitaires `node:test` (Selenium E2E intégré avec Docker en Phase 4/10)
- [x] **Phase 4** — Dockerfiles multi-stage non-root (`UID 10001`), `api-gateway`, NGINX & `compose.yaml` par profils (`infra`, `core`)
- [x] **Phase 5** — RabbitMQ (`helpdesk.events` & DLQ), Transactional Outbox Relay, `notification-service` + Mailpit, `Idempotency-Key`, Resilience4j Circuit Breaker
- [x] **Phase 6** — AI Platform (Ollama, LangGraph, Triage/Assignment/Diagnostic, MCP, A2A)
- [x] **Phase 7** — Redis Cache-Aside, Rate Limiting, Indexation `EXPLAIN ANALYZE`, NGINX CDN-like, k6
- [x] **Phase 8** — PostgreSQL Primary/Replica, Sharding & Consistent Hashing
- [x] **Phase 9** — Observabilité (Prometheus, Grafana, Loki, OpenTelemetry + Tempo)
- [x] **Phase 10** — Minikube Kubernetes + CI/CD (Jenkins local & GitHub Actions GHCR/Smoke)
- [x] **Phase 11** — Validation finale complète & support de démonstration

---

## 6. Prérequis & Démarrage

1. Copier `.env.example` vers `.env` et renseigner des valeurs locales uniquement :
   ```powershell
   Copy-Item .env.example .env
   ```
2. Prérequis logiciels cibles : Git, Docker Desktop (WSL2), Java 21 (ou build via Docker), Node.js 22+, Python 3.12 (ou conteneur Docker), Minikube & `kubectl` (Phase 10), Ollama (intégré à la stack `ai`).

### Profil IA (Phase 6)

```powershell
# Démarre PostgreSQL, RabbitMQ, helpdesk-core, Ollama et ai-platform
docker compose --profile ai up --build -d

# Télécharger une seule fois le modèle local (3B, compatible CPU)
docker compose exec ollama ollama pull qwen2.5:3b
```

- API IA (santé, agents A2A, outils MCP, exécutions) : `http://localhost:8084` (`/health`, `/a2a/<agent>/.well-known/agent-card.json`, `/api/ai/mcp/tools`, `/api/ai/executions`).
- Si Ollama est indisponible, la plateforme reste utilisable : les tickets passent en revue humaine (`AI_FAILED`) sans bloquer le HelpDesk.

---

### Phase 7 — Cache Redis, Rate Limiting, CDN & k6

```powershell
# Redis est désormais requis par helpdesk-core et api-gateway (profil core)
docker compose --profile core up --build -d
```

- **Cache-Aside** : `GET /api/categories` est mis en cache Redis (TTL 10 min) et invalidé à chaque écriture (`@CacheEvict`). Vérification : `docker exec omorgl-redis-1 redis-cli -a $env:REDIS_PASSWORD --scan --pattern 'helpdesk:cache:*'`.
- **Rate Limiting** : limites par route (`auth` 5 req/s burst 10, création ticket 2/5, diagnostic IA 1/2, reste 20/40) ; au-delà, HTTP `429` + `Retry-After`. Métrique `gateway_requests_rate_limited` sur `http://localhost:8081/actuator/prometheus`.
- **CDN-like** : NGINX cache `/_next/static/` et les assets avec `X-Cache-Status: MISS` puis `HIT` ; `/api/**` reste `no-store`.
- **Indexation** : benchmark `EXPLAIN ANALYZE` (~100× plus rapide) — voir [docs/database/index-benchmark.md](docs/database/index-benchmark.md).
- **Tests de charge** : scripts k6 et procédure dans [tests/performance/README.md](tests/performance/README.md).

### Phase 8 - Réplication PostgreSQL, Sharding & Consistent Hashing

```powershell
# Primary + réplica streaming + 2 shards
docker compose --profile infra --profile db-dist up -d postgres postgres-replica postgres-shard-0 postgres-shard-1

# Démo réplication (rôle/pg_hba idempotents + read-after-write)
pwsh ./tests/distributed/replication-demo.ps1

# Comparaison clés déplacées : consistent hashing vs hash % N
python tests/distributed/consistent-hashing-rebalance.py
```

- **Réplication streaming** : primary + standby (`pg_basebackup -R`, `.pgpass`), routage Spring des transactions `@Transactional(readOnly = true)` vers le réplica via `ReplicationRoutingDataSource` (`DB_REPLICATION_ENABLED=true`).
- **Sharding applicatif** : `ticket_history` & `ai_agent_executions` répartis sur 2 instances selon `ticket_id` (`SHARDING_ENABLED=true`), endpoints `/internal/shards/*`.
- **Consistent Hashing** : anneau SHA-256 + 100 virtual nodes ; ajout d'un 3e shard déplace ~35 % des clés contre ~66 % en `hash % N`.
- Détails, mesures et limites : [docs/database/replication-sharding.md](docs/database/replication-sharding.md).

### Phase 9 — Observabilité (Prometheus, Grafana, Loki, Tempo)

```powershell
# Backend + stack d'observabilité (profil observability)
docker compose --profile core --profile observability up --build -d

# Vérification automatisée : métriques, logs, traces, datasources et dashboard
pwsh ./tests/observability/observability-demo.ps1
```

- **Métriques** : Prometheus scrape `/actuator/prometheus` (core, gateway, notification) et `/metrics` (ai-platform). Dashboard provisionné `HelpDesk AI - Observability Overview` (`http://localhost:3001`, admin / `GRAFANA_ADMIN_PASSWORD`).
- **Traces** : instrumentation Micrometer/OTel Java + OpenTelemetry Python → OTel Collector (:4317/:4318) → Tempo (:3200). Propagation W3C vérifiée de `api-gateway` vers `helpdesk-core` ; les traces IA apparaissent sous `service.name=ai-platform`.
- **Logs** : Alloy collecte les logs Docker via le socket local → Loki (:3100), consultables dans Grafana (label `job="docker"`).
- **Preuves live** : 3 cibles Prometheus `up` (+ ai-platform), 200 traces Tempo dont gateway→core, trace IA `GET /api/ai/mcp/tools`, streams Loki, datasources Prometheus/Loki `OK`, Tempo configuré, dashboard provisionné. Tests : core 37/37, gateway 7/7, notification 3/3, ai-platform 8/8.
- Détails et commandes : [docs/monitoring/observability.md](docs/monitoring/observability.md).

### Phase 10 — Kubernetes Minikube & CI/CD

```powershell
# Build des images, démarrage Minikube, secrets, apply et attente des rollouts
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\deploy.ps1

# Smoke tests Cucumber @smoke via l'Ingress NGINX
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\smoke.ps1

# Jenkins local (profil ci)
docker compose --profile ci up --build -d
```

- **Kubernetes** : namespace `helpdesk-ai`, PostgreSQL `StatefulSet` + PVC, Deployments avec `initContainer`, probes, `RollingUpdate`, `securityContext`, Ingress NGINX (`helpdesk.local`) et HPA (core/gateway 2–4).
- **Secrets** : créés impérativement par `deploy.ps1` ou GitHub Actions, jamais commités.
- **CI/CD** : `Jenkinsfile` local (tests, builds, smoke conditionnel) et `.github/workflows/ci.yml` (tests, GHCR, Minikube éphémère, `@smoke`, diagnostics).
- **Validation** : 25 objets rendus par Kustomize, tous les rollouts terminés, scénario `@smoke` réussi (frontend 200, core `UP`, login invalide 400/401).
- Détails, incidents corrigés et limites : [docs/devops/phase10-kubernetes.md](docs/devops/phase10-kubernetes.md).

### Phase 11 — Validation finale & support de démonstration

```powershell
# Validation complète : backend, frontend, IA, configuration et Kubernetes
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\validation\final-validation.ps1

# Validation rapide sans cluster
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\validation\final-validation.ps1 -SkipKubernetes
```

- **Preuves** : core 37/37, gateway 7/7, notification 3/3, frontend 4/4, ai-platform 8/8, build Next.js réussi, Kustomize 25 objets, Compose valide, pods prêts, HPA alimenté et scénario `@smoke` 1/1.
- **Démonstration** : runbook Compose et Minikube, parcours RBAC/tickets/IA/notifications/observabilité et checklist de soutenance.
- **Limites** : CI Jenkins/GitHub non rejouée localement, Minikube mono-nœud, IA `mock` dans le cluster.
- Détails : [docs/devops/phase11-final-validation.md](docs/devops/phase11-final-validation.md).

---

## 7. Limites connues et transparence

- **CDN** : le cache statique NGINX démontre localement les en-têtes `Cache-Control` et `HIT/MISS`, sans réseau mondial de points de présence (PoP).
- **Réplication & Sharding** : exécutés sur un seul hôte local à des fins pédagogiques (tolérance de panne physique non couverte).
- **Observabilité** : stack Prometheus/Loki/Tempo/Grafana mono-nœud, stockage local et rétention courte (7 j métriques, 24 h logs, 1 h traces) ; pas d'alerting ni de haute disponibilité.
- **Secrets Kubernetes** : encodés en base64 dans Minikube (non chiffrés au repos par défaut), jamais commités dans Git.
- **Cluster Kubernetes** : Minikube mono-nœud avec images locales (`helpdesk/*:phase10`) ; GHCR est publié par la CI mais le déploiement éphémère reconstruit ses images. L'IA tourne en mode `mock` dans le cluster pour préserver la RAM.
- **Atelier 5** : les pages 50–54 du manuel n'étant pas présentes dans l'extrait PDF fourni, seule la partie inspectée (pages 39–49) est référencée.
