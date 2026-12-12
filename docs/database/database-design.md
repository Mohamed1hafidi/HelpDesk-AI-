# Conception de Base de Données — HelpDesk AI

## 1. Propriété des données (*Database Ownership*)

Chaque microservice est exclusivement propriétaire de ses données. En développement sur ordinateur portable (16 Go RAM), un serveur **PostgreSQL 16** unique héberge **trois schémas isolés**, chacun muni de son propre utilisateur aux privilèges minimaux :

| Microservice | Schéma PostgreSQL | Utilisateur dédié | Tables possédées |
|---|---|---|---|
| `helpdesk-core` | `helpdesk_core` | `helpdesk_core_user` | `users`, `categories`, `tickets`, `comments`, `ticket_history`, `technician_skills`, `refresh_tokens`, `idempotency_records`, `outbox_events` |
| `notification-service` | `notifications` | `notification_user` | `notifications`, `processed_events` |
| `ai-platform` | `ai_platform` | `ai_platform_user` | `ai_agent_executions`, `agent_execution_steps`, `processed_events` |

> **Interdiction stricte :** aucun service n'effectue de requête SQL directe sur le schéma d'un autre service. Toute donnée inter-service transite par API REST sécurisée (via Gateway / token interne) ou par événement RabbitMQ.

---

## 2. Diagramme Entité-Relation (ER)

```mermaid
erDiagram
    USERS ||--o{ TICKETS : "creates (creator_id)"
    USERS ||--o{ TICKETS : "assigned_to (technician_id)"
    USERS ||--o{ COMMENTS : "authors"
    USERS ||--o{ TECHNICIAN_SKILLS : "has"
    USERS ||--o{ REFRESH_TOKENS : "owns"
    CATEGORIES ||--o{ TICKETS : "classifies"
    CATEGORIES ||--o{ TECHNICIAN_SKILLS : "targets"
    TICKETS ||--o{ COMMENTS : "contains"
    TICKETS ||--o{ TICKET_HISTORY : "audits"
    TICKETS ||--o{ AI_AGENT_EXECUTIONS : "triggers"
    AI_AGENT_EXECUTIONS ||--o{ AGENT_EXECUTION_STEPS : "traces"

    USERS {
        uuid id PK
        varchar email UK "NOT NULL"
        varchar password_hash "NOT NULL (BCrypt)"
        varchar full_name "NOT NULL"
        varchar role "EMPLOYEE | TECHNICIAN | ADMIN"
        boolean available "DEFAULT true"
        int max_concurrent_tickets "DEFAULT 5"
        timestamp created_at
        timestamp updated_at
    }

    CATEGORIES {
        uuid id PK
        varchar code UK "NETWORK, DATABASE, ACCESS..."
        varchar name "NOT NULL"
        text description
        boolean active "DEFAULT true"
        timestamp created_at
        timestamp updated_at
    }

    TICKETS {
        uuid id PK
        varchar reference UK "TKT-YYYY-NNNNNN"
        varchar title "NOT NULL"
        text description "NOT NULL"
        uuid category_id FK
        varchar priority "LOW | MEDIUM | HIGH | CRITICAL"
        varchar status "OPEN | AI_PENDING | TRIAGED | ASSIGNED | IN_PROGRESS | WAITING_FOR_USER | RESOLVED | CLOSED | AI_FAILED"
        uuid creator_id FK "NOT NULL"
        uuid technician_id FK "NULLABLE"
        jsonb attachments_metadata
        timestamp resolved_at
        timestamp closed_at
        timestamp created_at
        timestamp updated_at
        bigint version "Optimistic locking"
    }

    COMMENTS {
        uuid id PK
        uuid ticket_id FK "NOT NULL"
        uuid author_id FK "NOT NULL"
        text content "NOT NULL"
        boolean is_resolution_report "DEFAULT false"
        timestamp created_at
    }

    TICKET_HISTORY {
        uuid id PK
        uuid ticket_id FK "NOT NULL"
        uuid actor_id
        varchar action "CREATED | STATUS_CHANGED | ASSIGNED | REOPENED | AI_TRIAGED"
        varchar old_status
        varchar new_status
        jsonb details
        timestamp created_at
    }

    TECHNICIAN_SKILLS {
        uuid id PK
        uuid technician_id FK "NOT NULL"
        uuid category_id FK "NOT NULL"
        int proficiency_level "CHECK 1..5"
        timestamp created_at
    }

    REFRESH_TOKENS {
        uuid id PK
        uuid user_id FK "NOT NULL"
        varchar token_hash UK "NOT NULL"
        timestamp expires_at "NOT NULL"
        boolean revoked "DEFAULT false"
        timestamp created_at
    }

    IDEMPOTENCY_RECORDS {
        uuid id PK
        varchar idempotency_key UK "NOT NULL"
        varchar endpoint "NOT NULL"
        varchar request_hash "NOT NULL (SHA-256)"
        int response_status
        jsonb response_body
        timestamp expires_at "NOT NULL"
        timestamp created_at
    }

    OUTBOX_EVENTS {
        uuid id PK
        varchar aggregate_type "TICKET"
        varchar aggregate_id "NOT NULL"
        varchar event_type "NOT NULL"
        varchar routing_key "NOT NULL"
        jsonb payload "NOT NULL"
        varchar status "PENDING | PUBLISHED | FAILED"
        int retry_count "DEFAULT 0"
        timestamp created_at
        timestamp published_at
    }

    NOTIFICATIONS {
        uuid id PK
        uuid recipient_id "NOT NULL"
        uuid ticket_id
        varchar channel "IN_APP | EMAIL_SIMULATED"
        varchar subject "NOT NULL"
        text body "NOT NULL"
        varchar status "PENDING | SENT | FAILED"
        int retry_count "DEFAULT 0"
        timestamp created_at
        timestamp sent_at
    }

    AI_AGENT_EXECUTIONS {
        uuid id PK
        uuid ticket_id "NOT NULL"
        varchar execution_type "TRIAGE | ASSIGNMENT | DIAGNOSTIC"
        varchar trace_id
        varchar status "PENDING | COMPLETED | FAILED | HUMAN_REVIEW_REQUIRED"
        jsonb input_snapshot
        jsonb output_payload
        float confidence
        text error_message
        int duration_ms
        timestamp created_at
        timestamp completed_at
    }

    AGENT_EXECUTION_STEPS {
        uuid id PK
        uuid execution_id FK "NOT NULL"
        varchar agent_name "triage | assignment | diagnostic"
        varchar protocol "LANGGRAPH | A2A | MCP | OLLAMA"
        varchar step_name
        jsonb payload
        int duration_ms
        timestamp created_at
    }
```

---

## 3. Machine à états des Tickets (Règles métier strictes)

Les transitions invalides sont rejetées avec une erreur HTTP `409 Conflict` ou `422 Unprocessable Entity`. Un ticket `CLOSED` ne peut jamais être réouvert via une mise à jour standard de statut : il requiert l'endpoint explicite `POST /api/tickets/{id}/reopen` réservé aux rôles autorisés (`ADMIN` ou créateur selon règle documentée).

```mermaid
stateDiagram-v2
    [*] --> OPEN : Création ticket
    OPEN --> AI_PENDING : Envoi Outbox vers AI Platform
    OPEN --> TRIAGED : Triage manuel Admin
    AI_PENDING --> TRIAGED : Suggestion Triage validée
    AI_PENDING --> AI_FAILED : Timeout / Erreur Ollama / Confiance insuffisante
    AI_FAILED --> TRIAGED : Reprise manuelle ou retry IA réussi
    TRIAGED --> ASSIGNED : Assignation technicien validée
    ASSIGNED --> IN_PROGRESS : Prise en charge technicien
    IN_PROGRESS --> WAITING_FOR_USER : Demande précision employé
    WAITING_FOR_USER --> IN_PROGRESS : Réponse employé
    IN_PROGRESS --> RESOLVED : Rapport de résolution ajouté
    RESOLVED --> CLOSED : Clôture validée
    CLOSED --> OPEN : Endpoint explicite /reopen uniquement
```

---

## 4. Indexation et compromis de performance

| Index | Colonnes | Justification | Coût assumé |
|---|---|---|---|
| `idx_tickets_status_created` | `(status, created_at DESC)` | Liste paginée filtrée par statut (page d'accueil & dashboards) | Léger surcoût B-Tree à l'INSERT/UPDATE |
| `idx_tickets_tech_status` | `(technician_id, status)` | Calcul déterministe de charge et vue technicien | Faible coût ; cardinalité modérée |
| `idx_tickets_category_prio` | `(category_id, priority)` | Statistiques et filtrage admin | Faible |
| `idx_tickets_creator_created` | `(creator_id, created_at DESC)` | Mes tickets (employé) | Faible |
| `idx_outbox_pending` | `(created_at) WHERE status = 'PENDING'` | Index partiel : garde l'index minuscule même si des millions d'événements sont `PUBLISHED` | Quasi nul après publication |
| `idx_history_ticket_created` | `(ticket_id, created_at DESC)` | Chronologie d'un ticket | Croissance proportionnelle aux événements |

En Phase 7, chaque index clé est évalué avant/après via `EXPLAIN ANALYZE` sur un jeu de données synthétique (50 000 tickets). Résultat mesuré : la requête `status = 'OPEN' ORDER BY created_at DESC LIMIT 20` passe de **5,581 ms (Seq Scan + Sort)** à **0,056 ms (Index Scan `idx_tickets_status_created`)**, soit ~100× plus rapide ; l'index partiel Outbox reste à **128 kB**. Détails, plans bruts et commande de reproduction : [`index-benchmark.md`](index-benchmark.md), script [`tests/performance/sql/index-benchmark.sql`](../../tests/performance/sql/index-benchmark.sql).

---

## 5. Évolution distribuée (Phase 8)

1. **Réplication (Primary / Read Replica)** : *Streaming replication* asynchrone PostgreSQL. Les lectures tolérant un léger lag (listes globales, statistiques, historique) sont routées vers la Replica via `@Transactional(readOnly = true)`, tandis que les lectures critiques *read-after-write* (ex. consultation immédiate après création/mutation) forcent le Primary.
2. **Sharding + Consistent Hashing** : 2 instances PostgreSQL (`shard-0`, `shard-1`) dédiées aux tables volumineuses `ticket_history` et `ai_agent_executions`, routées par `ticket_id` via un anneau de hachage avec nœuds virtuels (*virtual nodes*) afin de comparer le déplacement de clés lors de l'ajout d'un 3e shard face au modulo classique (`hash % N`).
   - *Distinction clé* : le **partitionnement de table PostgreSQL** découpe une table sur un *même* serveur (gestion stockage/vacuum), tandis que le **sharding distribué** répartit les données sur des *instances/nœuds distincts* pour scaler horizontalement l'I/O et la capacité.
