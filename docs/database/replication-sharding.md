# Réplication PostgreSQL, Sharding & Consistent Hashing (Phase 8)

Cette page documente les concepts **13.7 (DB Replication)**, **13.8 (Sharding)** et
**13.9 (Consistent Hashing)** tels qu'implémentés localement.

## 1. Vue d'ensemble

```mermaid
flowchart LR
    Core["helpdesk-core"]
    Router["ReplicationRoutingDataSource\n(readOnly -> replica)"]
    Ring["ShardRouter\nSHA-256 + 100 vnodes"]
    P[("postgres\nprimary :5432")]
    R[("postgres-replica\n:5433")]
    S0[("postgres-shard-0\n:5434")]
    S1[("postgres-shard-1\n:5435")]

    Core --> Router
    Router -->|écritures / transactions RW| P
    Router -->|transactions readOnly| R
    P -->|WAL streaming| R
    Core --> Ring
    Ring -->|ticket_id| S0
    Ring -->|ticket_id| S1
```

| Profil Compose | Services |
|---|---|
| `infra` | `postgres` (primary), `redis`, `rabbitmq`, `mailpit` |
| `db-dist` | `postgres-replica`, `postgres-shard-0`, `postgres-shard-1` |

```powershell
# Primary + réplica streaming + 2 shards
docker compose --profile infra --profile db-dist up -d postgres postgres-replica postgres-shard-0 postgres-shard-1
```

## 2. Réplication streaming (13.7)

### Configuration

- Le primary est démarré avec `wal_level=replica`, `max_wal_senders=10`,
  `max_replication_slots=10`, `hot_standby=on`.
- `infrastructure/postgres/init-schemas.sh` crée le rôle de réplication
  (`POSTGRES_REPLICATION_USER`, défaut `replicator`) et ajoute une entrée
  `host replication <user> all scram-sha-256` dans `pg_hba.conf`.
- `infrastructure/postgres/replica-entrypoint.sh` :
  1. attend le primary (`pg_isready`) ;
  2. exécute `pg_basebackup -Fp -Xs -P -R` dans `PGDATA` (le `-R` écrit
     `standby.signal` + `primary_conninfo`) ;
  3. installe un `.pgpass` en `0600` pour que le standby puisse se reconnecter
     sans mot de passe en clair dans la configuration suivie par Git ;
  4. laisse la main à `docker-entrypoint.sh postgres`.
- Les volumes `donnees_replica`, `donnees_shard_0` et `donnees_shard_1` sont
  dédiés à la démo `db-dist`.

> **Volume déjà initialisé :** si `donnees_postgres` date d'une phase précédente,
> l'init-script n'est pas rejoué. Le script de démo vérifie/crée le rôle et
> l'entrée `pg_hba.conf` à chaud, puis appelle `pg_reload_conf()`.

### Routage Spring selon le type de transaction

`ReplicationRoutingDataSource` étend `AbstractRoutingDataSource` :

```java
return TransactionSynchronizationManager.isCurrentTransactionReadOnly()
    ? REPLICA
    : PRIMARY;
```

`DataSourceRoutingConfig` (actif si `app.datasource.replication.enabled=true`)
construit deux pools Hikari enveloppés dans `LazyConnectionDataSourceProxy` : le
choix du datasource est ainsi fait **au premier accès SQL**, après que Spring a
établi le flag `readOnly` de la transaction.

Conséquences pratiques :

- `@Transactional(readOnly = true)` → lectures sur le réplica ;
- écritures et transactions par défaut → primary ;
- une lecture **read-after-write** doit rester sur le primary (ou attendre la
  réplication) ; c'est un cas d'**eventual consistency** assumé.
- Sans transaction, le look-up retombe sur le primary.

### Démonstration

```powershell
pwsh ./tests/distributed/replication-demo.ps1            # stack laissée démarrée
pwsh ./tests/distributed/replication-demo.ps1 -Down      # stoppe db-dist à la fin
```

Le script :

1. démarre primary + réplica + shards ;
2. garantit rôle et `pg_hba.conf`, recharge la configuration ;
3. (re)crée le standby (`pg_basebackup` au premier démarrage) ;
4. vérifie `pg_is_in_recovery()` et une ligne `streaming` dans
   `pg_stat_replication` ;
5. insère une ligne sur le primary, attend sa visibilité sur le réplica et
   affiche `pg_last_xact_replay_timestamp()`.

**Résultat mesuré localement :**

```text
replica pg_is_in_recovery = t
pg_stat_replication -> 172.19.0.5/32|streaming|async
replica row visible = 1 (expected 1)
replica replay lag   = 0.343s
RESULT: streaming replication + read-after-write verified.
```

### Limites

- Un seul hôte physique : pas de haute disponibilité géo-distribuée ni de
  bascule automatique (failover) ;
- le lag de réplication rend les lectures sur réplica *eventually consistent* ;
- le standby est en lecture seule (`hot_standby`), toute écriture y échoue.

## 3. Sharding applicatif (13.8)

Les tables à fort volume sont réparties sur deux instances PostgreSQL :

| Table | Shard | Clé |
|---|---|---|
| `helpdesk_shard.ticket_history` | `shard-0` / `shard-1` | `ticket_id` (UUID) |
| `helpdesk_shard.ai_agent_executions` | `shard-0` / `shard-1` | `ticket_id` (UUID) |

- `ShardedStore` possède un `JdbcTemplate` par shard et route chaque
  enregistrement via `ShardRouter.route(ticketId)` ;
- `ShardingConfig` (actif si `app.sharding.enabled=true`) construit les
  `DriverManagerDataSource` vers `SHARD_0_URL` / `SHARD_1_URL` ;
- `InternalShardingController` expose `/internal/shards/stats`,
  `/internal/shards/history` (POST/GET) et `/internal/shards/executions` (POST)
  pour les démonstrations et les vérifications.

```yaml
app:
  sharding:
    enabled: false            # true pour la démo db-dist
    virtual-nodes: 100
    shards: [shard-0, shard-1]
    shard-0-url: jdbc:postgresql://postgres-shard-0:5432/helpdesk_ai
    shard-1-url: jdbc:postgresql://postgres-shard-1:5432/helpdesk_ai
```

Limites : pas de jointure SQL cross-shard, pas de transaction distribuée. Le
`stats()` permet de vérifier la répartition par shard.

## 4. Consistent Hashing (13.9)

`ConsistentHashRing` :

- SHA-256 tronqué sur 8 octets, masqué en `long` positif ;
- `TreeMap` / `bisect` : première position ≥ hash de la clé, sinon retour au
  début de l'anneau ;
- **100 virtual nodes** par shard par défaut (`app.sharding.virtual-nodes`) ;
- `route(key)` déterministe, `ringSize()` = shards × vnodes.

Le script de démonstration :

```powershell
python tests/distributed/consistent-hashing-rebalance.py
```

**Résultat mesuré (10 000 clés uuid5 déterministes, 100 vnodes) :**

```text
2 shards: shard-0=5275 (52.8%), shard-1=4725 (47.2%)
3 shards: shard-0=3233 (32.3%), shard-1=3256 (32.6%), shard-2=3511 (35.1%)
keys moved 2->3 shards (consistent hashing): 35.11%
keys moved 2->3 shards (hash % N)           : 65.94%
improvement                                 : 1.88x fewer moves
```

Le routage seul ne migre pas les données : un ajout de shard nécessite un script
de migration explicite (hors périmètre de la démo). La valeur pédagogique est le
**volume de clés déplacées**, proche de `1/N` en consistent hashing contre
`(N-1)/N` en modulo.

## 5. Vérifications automatisées

| Test | Couverture |
|---|---|
| `ConsistentHashRingTest` | déterminisme, distribution ~50/50, mouvement 2→3 < modulo |
| `ReplicationRoutingDataSourceTest` | `readOnly` → `replica`, sinon `primary` |
| `ShardRouterIntegrationTest` | 2 conteneurs PostgreSQL, 200 tickets, historique + exécutions répartis et relus |

```powershell
cd services/helpdesk-core
./mvnw.cmd -B test
# Tests run: 37, Failures: 0, Errors: 0, Skipped: 0
```

## 6. Variables d'environnement

| Variable | Rôle | Défaut Compose |
|---|---|---|
| `POSTGRES_REPLICATION_USER` | rôle WAL | `replicator` |
| `POSTGRES_REPLICATION_PASSWORD` | mot de passe du rôle | `local_dev_only_repl_password` |
| `POSTGRES_REPLICA_PORT` | port hôte du réplica | `5433` |
| `POSTGRES_SHARD_0_PORT` / `POSTGRES_SHARD_1_PORT` | ports hôtes des shards | `5434` / `5435` |
| `DB_REPLICATION_ENABLED` | active le routage primary/replica | `false` |
| `SHARDING_ENABLED` | active `ShardRouter` + endpoints internes | `false` |
