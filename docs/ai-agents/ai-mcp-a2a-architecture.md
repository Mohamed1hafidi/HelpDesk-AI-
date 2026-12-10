# Architecture IA, MCP et A2A — HelpDesk AI

## 1. Principes de conception IA

- **100 % Local & Gratuit** : inférence via **Ollama** avec modèle quantifié CPU-friendly (**`qwen2.5:3b`**), sans aucune API payante ni clé externe.
- **Découplage total** : `helpdesk-core` n'appelle jamais Ollama de manière synchrone lors de la création d'un ticket.
- **Zéro écriture directe du LLM** : les agents produisent des suggestions JSON validées par Pydantic côté Python puis revalidées par les règles métier déterministes côté `helpdesk-core`.
- **Tolérance aux pannes** : si Ollama est indisponible ou dépasse le timeout (`45s`), l'exécution passe en `AI_FAILED` avec bascule sur revue humaine.

---

## 2. Abstraction fournisseur LLM

```text
LLMProvider (Interface Python)
 ├── OllamaProvider   -> Appels HTTP locaux /api/chat avec format JSON Schema, timeout & retry borné
 └── MockLLMProvider  -> Réponses déterministes pour les tests unitaires / CI sans modèle téléchargé
```

---

## 3. Différence entre MCP et A2A

| Critère | **MCP (Model Context Protocol)** | **A2A (Agent-to-Agent Protocol)** |
|---|---|---|
| **Axe de communication** | **Vertical** : Agent ↔ Outils & Ressources externes | **Horizontal** : Agent ↔ Agent autonome |
| **But** | Donner à un agent un accès standardisé, typé et sécurisé à des données/actions (logs, santé, tickets) | Permettre à plusieurs agents spécialisés de se découvrir (*Agent Card*) et de collaborer sur des tâches |
| **Découverte** | `list_tools` / JSON Schema des paramètres | `/.well-known/agent.json` (*Agent Card* : nom, capacités, compétences) |
| **Cycle de vie** | Appel requête/réponse d'outil (`call_tool`) | Cycle de tâche A2A (`submitted` → `working` → `completed` / `failed`) avec `task_id` |
| **Usage dans HelpDesk AI** | Le **Diagnostic Agent** appelle le serveur MCP pour lire santé, pods, logs et historique | L'**Orchestrator** et le **Triage Agent** communiquent avec l'**Assignment Agent** et le **Diagnostic Agent** via le SDK A2A réel |

---

## 4. Workflow Agentique Complet (RabbitMQ + LangGraph + A2A + MCP)

```mermaid
sequenceDiagram
    autonumber
    participant Emp as Employé
    participant Core as HelpDesk Core
    participant RMQ as RabbitMQ
    participant Orch as AI Orchestrator (LangGraph)
    participant Triage as Triage Agent (A2A)
    participant Assign as Assignment Agent (A2A)
    participant Diag as Diagnostic Agent (A2A)
    participant MCP as MCP Server (Read-Only)
    participant Notif as Notification Service

    Emp->>Core: POST /api/tickets
    Core->>Core: Sauvegarde OPEN -> AI_PENDING + Outbox
    Core-->>Emp: 201 Created (sans attendre l'IA)
    Core->>RMQ: Publish ticket.created

    RMQ->>Orch: Consume ticket.created
    Orch->>Triage: A2A SendTask (analyse description)
    Triage-->>Orch: JSON (category, priority, confidence, keywords, reason)

    alt confidence >= 0.65
        Orch->>Assign: A2A SendTask (résultat Triage + métadonnées)
        Assign->>Core: GET techniciens éligibles + charge réelle
        Assign-->>Orch: Classement motivé des techniciens
        Orch->>Core: POST /internal/ai/triage-assignment (validation déterministe)
        Core->>RMQ: Publish ticket.assigned
        RMQ->>Notif: Générer notification technicien
    else confidence < 0.65 ou échec LLM
        Orch->>Core: POST /internal/ai/human-review (AI_FAILED / TRIAGED manuel)
    end

    Note over Core,MCP: Flux Diagnostic à la demande du Technicien
    Core->>RMQ: Publish ai.diagnostic.requested
    RMQ->>Orch: Consume ai.diagnostic.requested
    Orch->>Diag: A2A SendTask (ticket_id + contexte)
    Diag->>MCP: list_tools + call_tool (santé, pods, logs, tickets similaires, KB)
    MCP-->>Diag: Résultats filtrés et structurés
    Diag-->>Orch: Rapport diagnostic + preuves + actions sûres
    Orch->>Core: Enregistre recommandation (approbation humaine requise)
```

---

## 5. Spécification des 3 Agents & des Outils MCP

### 5.1 Triage Agent
- **Rôle** : classifier le ticket, proposer une priorité, extraire des mots-clés et détecter les informations manquantes.
- **Sortie JSON stricte validée** :
  ```json
  {
    "category": "NETWORK",
    "priority": "HIGH",
    "confidence": 0.91,
    "reason": "The description indicates network connectivity problems.",
    "keywords": ["network", "connection", "timeout"],
    "missing_info": []
  }
  ```

### 5.2 Assignment Agent
- **Rôle** : recommander le meilleur technicien.
- **Garde-fou déterministe** : la disponibilité (`available`) et la charge (`active_tickets < max_concurrent_tickets`) sont calculées par `helpdesk-core`. Le LLM classe et justifie uniquement parmi les candidats éligibles fournis par le backend.

### 5.3 Diagnostic Agent & Serveur MCP
Le **Serveur MCP** implémenté avec le SDK officiel `mcp` expose uniquement des outils **en lecture seule** avec validation stricte des entrées, troncature des sorties, masquage de secrets et journalisation de chaque invocation :

| Outil MCP | Paramètres validés | Source interrogée | Garde-fou sécurité |
|---|---|---|---|
| `get_service_health` | `service_name` (enum liste blanche) | `/actuator/health` ou `/health` | Pas d'URL arbitraire (anti-SSRF) |
| `get_kubernetes_pods` | `namespace` (restreint à `helpdesk-ai`) | API K8s read-only (ou statut gracieux si absent) | Lecture seule, aucun secret lu |
| `get_recent_logs` | `service_name`, `limit` (`<= 100`), `level` | Loki API / logs locaux autorisés | Masquage regex de tokens/mots de passe |
| `search_similar_tickets` | `query`, `category`, `limit` (`<= 10`) | API interne `helpdesk-core` | Uniquement tickets résolus/autorisés |
| `get_ticket_history` | `ticket_id` (UUID) | API interne `helpdesk-core` | Contrôle d'accès via token interne |
| `search_knowledge_base` | `query`, `limit` (`<= 5`) | Base Markdown locale `docs/kb/` | Chemins confinés, lecture seule |
