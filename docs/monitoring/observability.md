# Observabilité — HelpDesk AI (Phase 9)

Stack locale **100 % gratuite** : métriques Prometheus, logs Loki (collectés par Grafana Alloy), traces OpenTelemetry/Tempo et visualisation Grafana. Tous les composants tournent dans le profil Compose `observability` et n'écoutent que sur `127.0.0.1`.

## 1. Composants

| Composant | Image | Port(s) | Rôle |
|---|---|---|---|
| Prometheus | `prom/prometheus:v3.1.0` | `9090` | Scrape métriques, rétention 7 j |
| Grafana | `grafana/grafana:11.4.0` | `3001 → 3000` | Datasources, dashboard, exploration |
| Loki | `grafana/loki:3.3.2` | `3100` | Stockage logs, rétention 24 h |
| Tempo | `grafana/tempo:2.6.1` | `3200` | Stockage traces, rétention 1 h, 512 Mo |
| OTel Collector | `otel/opentelemetry-collector-contrib:0.115.1` | `4317` (gRPC), `4318` (HTTP) | Réception OTLP → Tempo |
| Alloy | `grafana/alloy:v1.5.1` | `12345` | Collecte des logs Docker → Loki |

Volumes : `donnees_prometheus`, `donnees_loki`, `donnees_tempo`, `donnees_grafana`, `donnees_alloy`.

## 2. Flux

```text
Java/Python services ──/actuator/prometheus, /metrics──> Prometheus ──> Grafana
Java/Python services ──OTLP HTTP :4318──> OTel Collector ──> Tempo ──> Grafana
Conteneurs Docker ──socket──> Alloy ──> Loki ──> Grafana
```

- **Métriques** : `management.endpoints.web.exposure.include=health,info,prometheus` et tag commun `application` pour core/gateway/notification. ai-platform expose `/metrics` via `prometheus-fastapi-instrumentator`.
- **Traces** : Java via `micrometer-tracing-bridge-otel` + `opentelemetry-exporter-otlp` ; Python via `opentelemetry-sdk` + instrumentation FastAPI/HTTPX. Endpoint OTLP : `http://otel-collector:4318/v1/traces`, échantillonnage `OTEL_TRACING_SAMPLING_PROBABILITY` (1.0 par défaut en local).
- **Logs** : Alloy découvre les conteneurs via `/var/lib/docker.sock`, label `job="docker"`, labels `container`, `service`, `stream`.

## 3. Démarrage

```powershell
# Backend + observabilité
docker compose --profile core --profile observability up --build -d

# Ou uniquement les services utiles à la démo (sans frontend)
docker compose --profile core --profile observability up -d `
  postgres redis rabbitmq mailpit helpdesk-core notification-service api-gateway `
  prometheus loki tempo otel-collector grafana alloy
```

- Grafana : `http://localhost:3001` (`admin` / valeur de `GRAFANA_ADMIN_PASSWORD`, défaut local `local_dev_only_grafana_password`).
- Dashboard provisionné : **HelpDesk AI - Observability Overview**.
- Prometheus : `http://localhost:9090` ; Tempo : `http://localhost:3200` ; Loki : `http://localhost:3100`.

## 4. Instrumentation

| Service | Métriques | Traces |
|---|---|---|
| helpdesk-core | `micrometer-registry-prometheus`, `/actuator/prometheus` exposé sans JWT | Micrometer OTEL bridge, OTLP HTTP |
| api-gateway | idem + métriques rate limiting (`gateway_requests_rate_limited`) | Micrometer OTEL bridge, propagation W3C vers core |
| notification-service | idem | Micrometer OTEL bridge |
| ai-platform | `prometheus-client` + instrumentator, `/metrics` | SDK OpenTelemetry, FastAPI/HTTPX, opt-in si endpoint défini |

Variables principales (`compose.yaml` / `.env.example`) :

```text
OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://otel-collector:4318/v1/traces
OTEL_SERVICE_NAME=ai-platform
OTEL_TRACING_SAMPLING_PROBABILITY=1.0
PROMETHEUS_PORT=9090
GRAFANA_PORT=3001
LOKI_PORT=3100
TEMPO_PORT=3200
OTEL_COLLECTOR_GRPC_PORT=4317
OTEL_COLLECTOR_HTTP_PORT=4318
ALLOY_PORT=12345
GRAFANA_ADMIN_USER=admin
GRAFANA_ADMIN_PASSWORD=...
```

En tests, `management.tracing.enabled=false` évite tout export OTLP.

## 5. Vérification automatisée

```powershell
pwsh ./tests/observability/observability-demo.ps1
```

Le script démarre les services, attend leur disponibilité, s'authentifie via le gateway, récupère les catégories, puis vérifie :

1. cibles Prometheus `helpdesk-core`, `api-gateway`, `notification-service` à `up` ;
2. traces Tempo récentes (`/api/search?limit=200`) ;
3. propagation d'un même `traceId` entre `api-gateway` et `helpdesk-core` ;
4. streams Loki (`{job="docker"}`) ;
5. santé des datasources Grafana (Prometheus, Loki) et présence de la datasource Tempo + dashboard.

### Vérification de l'IA (traces/métriques Python)

```powershell
# Démarre uniquement ai-platform, sans Ollama (mock), avec les alias réseau du service
docker compose --profile ai run -d --no-deps --service-ports --use-aliases `
  --name omorgl-ai-platform-obs -e AI_PROVIDER=mock ai-platform

Invoke-WebRequest -UseBasicParsing http://localhost:8084/metrics
Invoke-RestMethod http://localhost:8084/api/ai/mcp/tools
# puis dans Tempo : { resource.service.name = "ai-platform" }
```

La cible Prometheus `ai-platform` doit passer `UP` après quelques secondes.

### Requêtes manuelles utiles

```text
# Prometheus
sum(up{job=~"helpdesk-core|api-gateway|notification-service"})
histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket[5m])) by (le, application))
sum(rate(gateway_requests_rate_limited_total[5m]))

# Loki (Grafana Explore)
{job="docker"} |= "ERROR"

# Tempo (TraceQL)
{ resource.service.name = "ai-platform" }
{ resource.service.name = "helpdesk-core" && name = "http get /api/categories" }
```

## 6. Preuves Phase 9 (exécution locale)

- Prometheus : **3/3** cibles backend `UP`, plus `ai-platform` `UP` (`http://ai-platform:8084/metrics`).
- Tempo : **200** traces récentes ; trace propagée `a5684d73e8ba2a4a0062e88f63a178ff` avec services `api-gateway,helpdesk-core` ; trace IA `GET /api/ai/mcp/tools` (`service.name=ai-platform`).
- Loki : streams `job="docker"` non vides (core/gateway/notification…).
- Grafana : Prometheus `OK`, Loki `OK`, Tempo configuré, dashboard `HelpDesk AI - Observability Overview` provisionné.
- Tests : helpdesk-core **37/37**, api-gateway **7/7**, notification-service **3/3**, ai-platform **8/8**.
- `docker compose --env-file <fichier> config -q` : OK ; `promtool check config` : SUCCESS ; configs Loki/Tempo validées ; JSON du dashboard valide.

## 7. Limites et exploitation

- **Mono-nœud** : Prometheus/Loki/Tempo/Grafana en un seul conteneur chacun, sans réplication ni haute disponibilité.
- **Rétention** : 7 j (métriques), 24 h (logs), 1 h (traces) ; stockage local Docker.
- **Alerting** : hors périmètre de la démonstration locale (règles Prometheus/Alertmanager non incluses).
- **Tempo** : limite augmentée à **512 Mo** ; à 256 Mo, un pic de requêtes de traces provoquait un redémarrage.
- **Healthchecks front** : Next.js/NGINX écoutent en IPv4 ; utiliser `127.0.0.1` (et non `localhost`, résolu en `::1` sous Alpine).
- **Tempo datasource** : l'endpoint de santé Grafana renvoie `404 method not implemented` pour Tempo ; le script considère la datasource configurée et valide les traces via l'API Tempo.
- **Sécurité** : ports publiés sur `127.0.0.1` uniquement ; mot de passe Grafana à remplacer hors développement local. Le socket Docker monté dans Alloy donne un accès hôte en lecture : usage local strictement.
