# Architecture Système — HelpDesk AI

## 1. Vue d'ensemble du système

**HelpDesk AI** est une plateforme modulaire de gestion d'incidents IT conçue selon les principes de l'architecture microservices, du *Domain-Driven Design* (Bounded Contexts) et d'une infrastructure **100 % gratuite et locale**.

```mermaid
flowchart LR
    User["Utilisateur / Navigateur"] -->|"HTTP :8080"| Nginx["NGINX Edge & Cache CDN-like"]
    Nginx -->|"Assets statiques (Cache HIT/MISS)"| Nginx
    Nginx -->|"UI /*"| FE["Frontend Next.js :3000"]
    Nginx -->|"API /api/*"| GW["API Gateway (Spring Cloud Gateway :8081)"]

    GW -->|"Rate Limiting / Cache"| Redis[("Redis :6379")]
    GW -->|"REST + JWT + Correlation-ID"| Core["HelpDesk Core Service (Java 21 :8082)"]

    Core -->|"Écritures / Lectures fortes"| PGPrim[("PostgreSQL Primary :5432")]
    Core -.->|"Lectures éligibles"| PGRep[("PostgreSQL Read Replica :5433")]
    Core -.->|"TicketHistory (Sharding Phase 8)"| PGShards[("Shards 0 & 1")]
    Core -->|"Cache-Aside"| Redis
    Core -->|"Transactional Outbox -> Events"| RMQ[["RabbitMQ :5672"]]

    RMQ -->|"notification.* / ticket.*"| Notif["Notification Service (Java 21 :8083)"]
    Notif -->|"SMTP local"| Mailpit["Mailpit (Simulation Email)"]
    Notif -->|"Persistance"| PGPrim

    RMQ -->|"ticket.created / ai.diagnostic.requested"| Orch["AI Orchestrator (Python / LangGraph :8084)"]
    Orch -->|"Protocole A2A"| Triage["Triage Agent"]
    Triage -->|"Protocole A2A"| Assign["Assignment Agent"]
    Orch -->|"Protocole A2A"| Diag["Diagnostic Agent"]

    Triage & Assign & Diag -->|"Inférence CPU"| Ollama["Ollama (qwen2.5:3b :11434)"]
    Diag -->|"Protocole MCP (Read-Only)"| MCP["MCP Server (:8085)"]
    MCP -->|"API interne / Santé / Logs"| Core

    Orch -->|"REST Validation / Suggestions"| GW

    GW & Core & Notif & Orch -->|"Métriques"| Prom["Prometheus :9090"]
    GW & Core & Notif & Orch -->|"Traces OTLP"| OTel["OTel Collector :4317/:4318"]
    OTel -->|"OTLP"| Tempo["Tempo :3200"]
    DockerLogs["Logs Docker"] -->|"Collecte"| Alloy["Alloy"]
    Alloy -->|"Push"| Loki["Loki :3100"]
    Prom & Tempo & Loki -->|"Requêtes"| Grafana["Grafana :3001"]
```

---

## 2. Bounded Contexts et Architecture Microservices

L'architecture évite la fragmentation excessive (anti-pattern des *nano-services*) en regroupant les données transactionnellement couplées dans `helpdesk-core`, tout en isolant les charges asynchrones, les notifications et l'IA.

```mermaid
flowchart TB
    subgraph Edge ["Couche Edge & Présentation"]
        NGINX["NGINX (Reverse Proxy, LB, Cache statique)"]
        NEXT["Next.js App (Employee / Technician / Admin)"]
    end

    subgraph CoreDomain ["Couche Cœur Métier (Java 21 / Spring Boot)"]
        GW["API Gateway (JWT, Rate Limit, Correlation-ID, Routing)"]
        CORE["HelpDesk Core (Users, RBAC, Tickets, Categories, Skills, Outbox, Idempotency)"]
        NOTIF["Notification Service (Events consumer, Retries, DLQ, Simulated Email)"]
    end

    subgraph AIDomain ["Couche Intelligence Artificielle (Python)"]
        ORCH["AI Orchestrator (LangGraph StateGraph)"]
        AGENTS["Agents A2A (Triage, Assignment, Diagnostic)"]
        MCPSRV["MCP Server (Outils diagnostic lecture seule)"]
        OLLAMA["Ollama Runtime (qwen2.5:3b CPU)"]
    end

    NGINX --> NEXT
    NGINX --> GW
    GW --> CORE
    CORE -->|RabbitMQ| NOTIF
    CORE -->|RabbitMQ| ORCH
    ORCH -->|A2A| AGENTS
    AGENTS -->|MCP| MCPSRV
    AGENTS -->|HTTP| OLLAMA
    ORCH -->|REST via Gateway| CORE
```

### Règles de frontières inter-services
1. **Zéro base partagée en écriture** : chaque service possède son schéma PostgreSQL (`helpdesk_core`, `notifications`, `ai_platform`).
2. **Communication synchrone (REST)** : uniquement pour les opérations métier immédiates (authentification, création/lecture de ticket, validation de suggestion IA).
3. **Communication asynchrone (RabbitMQ + Transactional Outbox)** : pour le déclenchement IA et les notifications.
4. **Protocoles IA dédiés** : **A2A** entre agents autonomes ; **MCP** entre le *Diagnostic Agent* et les outils techniques.
5. **Dégradation gracieuse** : si `ai-platform` ou `ollama` tombe, `helpdesk-core` continue d'enregistrer et traiter les tickets manuellement grâce au *Circuit Breaker* et à l'asynchrone.

---

## 3. Architecture de Déploiement (16 Go RAM — Développement & Minikube)

```mermaid
flowchart TB
    subgraph LocalDev ["Mode Développement (Docker Compose Profiles)"]
        P1["Profil infra: Postgres, Redis, RabbitMQ, Mailpit"]
        P2["Profil core: + Gateway, Core, Notification, Next.js, NGINX"]
        P3["Profil ai: + AI Platform, Ollama"]
        P4["Profil db-dist: Primary + Replica + Shard 0 + Shard 1"]
        P5["Profil observability: Prometheus, Grafana, Loki, Tempo, OTel Collector, Alloy"]
    end

    subgraph K8sMinikube ["Mode Orchestration (Minikube Local - Atelier 7)"]
        ING["NGINX Ingress Controller"]
        NS["Namespace: helpdesk-ai"]
        DEP["Deployments (Gateway, Core x2+, Notification, AI, Frontend) + HPA"]
        STS["StatefulSet: PostgreSQL + PVC"]
        SEC["K8s Secrets (hors Git) & ConfigMaps"]
        ING --> DEP
        DEP --> STS
        SEC --> DEP
    end
```

---

## 4. Chaîne CI/CD (Double approche : Jenkins Local + GitHub Actions)

Pour respecter à la fois la contrainte **100 % locale sans dépendance cloud** (Jenkins local) et les exigences académiques des **Ateliers 3, 6 et 7** (GitHub Actions, GHCR, Minikube éphémère), le projet met en œuvre deux pipelines cohérents :

```mermaid
flowchart LR
    Commit["Push / PR (feature/* -> develop -> main)"] --> Unit["1. Tests Unitaires & @DataJpaTest (JUnit 5 / Node test)"]
    Unit --> Static["2. Qualité & Sécurité (Checkstyle/Node check, Trivy)"]
    Static --> Accept["3. Tests Acceptation API & UI (Cucumber + Selenium Headless)"]
    Accept --> Build["4. Build Multi-Stage Docker (non-root UID 10001)"]
    Build -->|"GitHub main/tag v*"| Pub["5. Publish Image (Local Registry / GHCR sha + semver)"]
    Pub --> Deploy["6. Deploy Kubernetes (Minikube local ou éphémère)"]
    Deploy --> Smoke["7. Smoke Tests (@smoke) & Diagnostic auto si échec"]
```

- **Jenkins local** (`Jenkinsfile`, profil Compose `ci`) : tests Maven/Next.js/pytest, builds d'images et smoke conditionnel si `SMOKE_BASE_URL` est fourni.
- **GitHub Actions** (`.github/workflows/ci.yml`) : tests, publication GHCR sur `main`/tags, déploiement Minikube éphémère, smoke `@smoke` et artefacts de diagnostic en cas d'échec.
- Les manifests sont regroupés dans `infrastructure/kubernetes/` et appliqués avec Kustomize (`kubectl apply -k`).

---

## 5. Classification Réel vs Simulé (Transparence académique)

| Composant / Fonctionnalité | Classification | Détail exact |
|---|---|---|
| API REST, RBAC JWT, Machine à états, CRUD | **Implémentation locale réelle** | Java 21 / Spring Boot / PostgreSQL |
| Cache-Aside & Rate Limiting distribué | **Implémentation locale réelle** | Redis Cache-Aside (catégories, TTL 10 min + invalidation) + Spring Cloud Gateway `RedisRateLimiter` (token bucket partagé, 429 + `Retry-After`) |
| Broker asynchrone, Retry, DLQ, Outbox, Idempotence | **Implémentation locale réelle** | RabbitMQ + PostgreSQL |
| Circuit Breakers | **Implémentation locale réelle** | Resilience4j |
| Agents IA, LangGraph, Ollama, MCP, A2A | **Implémentation locale réelle** | Python + SDK officiels `mcp` & `a2a-sdk` + `qwen2.5:3b` CPU |
| Tests Pyramide (JUnit 5, Cucumber Gherkin FR, Selenium) | **Implémentation locale réelle** | Exécutables localement et en CI |
| Load Balancing & Horizontal Scaling | **Démonstration locale Kubernetes** | Minikube + Metrics Server + HPA (borné à 2–4 réplicas) |
| CDN | **Prototype éducatif local (NGINX)** | `proxy_cache` sur `/_next/static/` + assets avec `X-Cache-Status: MISS/HIT` ; pas de réseau mondial PoP ; `/api/**` en `no-store` |
| Réplication PostgreSQL | **Démonstration locale fonctionnelle** | 1 Primary + 1 Replica sur la même machine |
| Sharding & Consistent Hashing | **Prototype fonctionnel pédagogique** | 2 shards PostgreSQL locaux + Hash Ring avec vnodes + script rééquilibrage |
| Livraison e-mail | **Simulation locale** | Mailpit (SMTP local) + table `notifications` |
