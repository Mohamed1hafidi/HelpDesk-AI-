# Architecture des Systèmes Distribués — HelpDesk AI

## 1. Flux d'événements RabbitMQ & Transactional Outbox

```mermaid
flowchart LR
    Core["HelpDesk Core"] -->|"1. Même transaction SQL"| DB[("tickets + outbox_events")]
    Relay["Outbox Relay Scheduler"] -->|"2. Lit PENDING"| DB
    Relay -->|"3. Publish (Publisher Confirms)"| EX{{"Topic Exchange: helpdesk.events"}}

    EX -->|"ticket.created"| QAI["Queue: ai.triage.queue"]
    EX -->|"ai.diagnostic.requested"| QDIAG["Queue: ai.diagnostic.queue"]
    EX -->|"ticket.assigned / ticket.resolved"| QNOTIF["Queue: notification.queue"]

    QAI -->|"Echec après retries"| DLX{{"Dead Letter Exchange: helpdesk.dlx"}}
    QNOTIF -->|"Echec après retries"| DLX
    DLX --> DLQ["Dead Letter Queues (*.dlq)"]
```

---

## 2. Matrice des 13 concepts distribués (Section 13)

| # | Concept | Problème résolu | Implémentation & Configuration | Tests & Démonstration | Limites & Observabilité | Classification |
|---|---|---|---|---|---|---|
| **13.1** | **Load Balancing** | Répartir la charge et éviter un SPOF applicatif | NGINX `upstream` + K8s `Service` devant >= 2 réplicas `helpdesk-core` / `api-gateway` | Requêtes successives montrant différents `X-Served-By` (ID pod/instance) + test k6 | Limité à 2–3 réplicas sur 16 Go ; métriques `http_server_requests` par instance | **Démonstration locale fonctionnelle** |
| **13.2** | **CDN** | Accélérer les ressources statiques et réduire la charge origine | NGINX `proxy_cache` sur `/_next/static/` (30 min) et assets statiques (10 min) (`Cache-Control`, `X-Cache-Status: HIT/MISS`) | Comparaison 1er appel (`MISS`) vs 2e (`HIT`) + purge locale ; vérification non-cache sur `/api/*` privé | Pas de PoP géographiques mondiaux ; suivi via `X-Cache-Status` et logs NGINX | **Implémenté Phase 7 (prototype éducatif local)** |
| **13.3** | **Caching** | Réduire la latence DB et la charge sur données peu volatiles | Redis *Cache-Aside* sur `categories` (TTL 10 min, clé `helpdesk:cache:categories::<activeOnly>`) + `@CacheEvict` sur écriture ; extension `dashboard-stats`/`technician-skills` prévue | Test Testcontainers MISS → HIT → invalidation après mutation + mesure latence | Risque de données périmées si TTL trop long ; `CacheErrorHandler` dégrade vers PostgreSQL | **Implémenté Phase 7** |
| **13.4** | **Rate Limiting** | Protéger contre abus, brute-force login et saturation IA | Spring Cloud Gateway + Redis *Token Bucket* par route (`auth` 5/10, `create-ticket` 2/5, `ai-diagnostic` 1/2, `api` 20/40, bucket partagé) | Burst k6 / script API déclenchant HTTP `429` + header `Retry-After` sur 2 instances Gateway | Horloge/latence Redis locale ; compteur `gateway_requests_rate_limited{route}` | **Implémenté Phase 7** |
| **13.5** | **Horizontal Scaling** | Adapter la capacité à la charge CPU | K8s `Deployment` + `Metrics Server` + `HPA` (min 2, max 3–4 sur 16 Go, CPU 70 %) | Montée en charge k6 sur Minikube avec `kubectl get hpa -w` | Borné par la RAM du PC ; validé uniquement si Metrics Server actif | **Démonstration K8s locale** |
| **13.6** | **Database Indexing** | Accélérer les requêtes filtrées et triées | Index simples et composites `(status, created_at DESC)`, index partiel Outbox | Benchmark `EXPLAIN ANALYZE` avant/après sur 50k tickets : **5,581 ms → 0,056 ms (~100×)** ; Outbox **4,216 ms → 0,047 ms** | Surcoût écriture/disque mesuré via `pg_relation_size` (index composite 1720 kB, partiel 128 kB) | **Implémenté Phase 7** |
| **13.7** | **DB Replication** | Séparer lectures analytiques des écritures transactionnelles | PostgreSQL Primary + Read Replica (streaming) + routage Spring selon `@Transactional(readOnly)` | Mesure `pg_stat_replication` lag + test read-after-write sur Primary + simulation arrêt Replica | Sur même machine physique (pas de haute disponibilité géo-distribuée) | **Implémenté Phase 8 (démo locale)** |
| **13.8** | **Sharding** | Dépasser la limite d'une seule DB sur données volumineuses | 2 instances PostgreSQL (`shard-0`, `shard-1`) pour `ticket_history` & `ai_agent_executions` + `ShardRouter` | Insertion de N tickets et inspection directe de la répartition dans chaque shard | Pas de jointures SQL cross-shard ; métriques par datasource | **Implémenté Phase 8 (pédagogique multi-instances)** |
| **13.9** | **Consistent Hashing** | Minimiser le déplacement de données lors d'ajout/retrait de shard | Anneau SHA-256 + 100 *virtual nodes* par shard + démo ajout 3e shard + script rééquilibrage | Tests unitaires déterminisme + comparaison % de clés déplacées vs `hash % N` | Le routage seul ne déplace pas les données : script de migration explicite fourni | **Implémenté Phase 8 (routage & rééquilibrage)** |
| **13.10** | **Eventual Consistency** | Éviter de bloquer l'utilisateur sur des traitements longs | Ticket `OPEN`/`AI_PENDING` commité de suite ; triage, assignation & notif convergent via RabbitMQ | Observation des états intermédiaires puis convergence finale dans l'UI/API | Délai asynchrone visible ; tracé bout-en-bout via `trace_id` & `ticket_history` | **Implémentation locale réelle** |
| **13.11** | **Message Queues** | Découplage, lissage de charge et garantie de livraison | RabbitMQ Topic Exchanges, ACK manuel, retry TTL/backoff, DLQ + **Transactional Outbox** | Coupure consommateur / erreur volontaire → passage en retry puis DLQ | Ordre strict garanti uniquement par clé/file ; jauge `rabbitmq_queue_messages` | **Implémentation locale réelle** |
| **13.12** | **Idempotency** | Éviter doublons sur retries réseau ou double livraison | Table `idempotency_records` (clé, hash SHA-256, résultat, TTL) + table `processed_events` | Rejeu requête identique (même réponse), payload différent (HTTP `409`), requêtes concurrentes | Rétention bornée par TTL ; logs et métriques `idempotency_hits_total` | **Implémentation locale réelle** |
| **13.13** | **Circuit Breakers** | Isoler les pannes d'un service aval (AI / Notification) | Resilience4j (`CLOSED`, `OPEN`, `HALF_OPEN`, timeout, bulkhead, fallback) | Extinction Ollama/AI → ouverture circuit → création ticket continue → rétablissement | Réglage fin des seuils pour éviter faux positifs sur CPU lent ; métriques Resilience4j | **Implémentation locale réelle** |

> **Observabilité transverse (Phase 9)** : métriques Prometheus, logs Loki via Alloy et traces OTLP gateway → core → Tempo permettent de corréler les flux ci-dessus (`trace_id`, statut HTTP, latence p95, 429, files RabbitMQ). Voir [docs/monitoring/observability.md](../monitoring/observability.md).
