# Phase 10 — Kubernetes Minikube & CI/CD

> Statut : **implémenté et validé localement** (manifests, déploiement Minikube et smoke tests).
> Portée : Ateliers 3 et 7 — chaîne CI/CD, Kubernetes, Ingress et tests `@smoke`.

---

## 1. Objectifs

- Déployer l'ensemble HelpDesk AI dans un cluster **Minikube** local avec un namespace dédié.
- Décrire l'infrastructure en YAML : `Namespace`, `ConfigMap`, `Secret` impératif, `StatefulSet` PostgreSQL, `Deployment`, `Service`, `Ingress`, `HPA` et sondes de santé.
- Fournir **deux pipelines cohérents** :
  - **Jenkins local** (100 % offline), pour les tests, les builds d'images et le smoke optionnel ;
  - **GitHub Actions** pour les tests, la publication GHCR et le déploiement Minikube éphémère sur `main` / tags.
- Valider le déploiement avec des scénarios **Cucumber `@smoke`** exécutés à travers l'Ingress NGINX.

---

## 2. Arborescence

```text
infrastructure/
├── kubernetes/
│   ├── namespace.yaml            # Namespace helpdesk-ai
│   ├── configmap.yaml            # Configuration non sensible partagée
│   ├── secret.example.yaml       # Modèle documentaire, jamais appliqué
│   ├── postgres.yaml             # Service + StatefulSet + PVC + init ConfigMap
│   ├── redis.yaml                # Deployment + Service + PVC RWO
│   ├── rabbitmq.yaml             # Deployment + Service + PVC RWO
│   ├── mailpit.yaml              # SMTP/UI locale
│   ├── helpdesk-core.yaml        # 2 réplicas, initContainer, probes, resources
│   ├── notification-service.yaml # 1 réplica, initContainer, probes
│   ├── api-gateway.yaml          # 2 réplicas, initContainer, probes
│   ├── ai-platform.yaml          # 1 réplica, provider mock (sans Ollama)
│   ├── frontend.yaml             # 2 réplicas Next.js
│   ├── ingress.yaml              # Host helpdesk.local
│   ├── hpa.yaml                  # HPA CPU core + gateway (2 à 4)
│   └── kustomization.yaml        # Agrégation + tag d'images phase10
├── jenkins/
│   ├── Dockerfile                # Image Jenkins locale (Maven, Node, Python, kubectl, Docker CLI)
│   └── plugins.txt               # Plugins Jenkins minimaux
tests/
├── kubernetes/
│   ├── deploy.ps1                # Build + chargement Minikube + secrets + apply + rollout
│   ├── smoke.ps1                 # Port-forward Ingress + tests Cucumber @smoke
│   └── teardown.ps1              # Suppression namespace / arrêt Minikube
└── acceptance/
    ├── pom.xml                   # Module Cucumber autonome
    └── src/test/...              # RunCucumberTest, SmokeSteps, smoke.feature
.github/workflows/ci.yml         # Tests, GHCR, Minikube éphémère, @smoke, diagnostics
Jenkinsfile                      # Pipeline Jenkins local
```

---

## 3. Architecture déployée

```text
Navigateur / tests
        │  Host: helpdesk.local
        ▼
Ingress NGINX (namespace ingress-nginx)
        ├── /api              → Service api-gateway:8081
        ├── /actuator/health  → Service helpdesk-core:8082
        └── /                  → Service frontend:3000

Namespace helpdesk-ai
├── frontend (2 réplicas)
├── api-gateway (2 réplicas, HPA 2–4)
├── helpdesk-core (2 réplicas, HPA 2–4)
├── notification-service (1 réplica)
├── ai-platform (1 réplica, AI_PROVIDER=mock)
├── mailpit
├── redis + PVC 1 Gi
├── rabbitmq + PVC 1 Gi
└── postgres StatefulSet + PVC 2 Gi
```

### Choix techniques

- **PostgreSQL** : `StatefulSet` avec `volumeClaimTemplates`, `PGDATA` dédié et script d'initialisation monté depuis le ConfigMap `postgres-init`.
- **Services stateful Redis/RabbitMQ** : strategy `Recreate` et PVC `ReadWriteOnce` pour éviter le multi-attachement sur un nœud Minikube.
- **Probes** : `startupProbe`, `readinessProbe` et `livenessProbe` HTTP sur les services Spring/Next.js ; le core expose `liveness` et `readiness` distincts.
- **Sécurité** : `runAsNonRoot`, `runAsUser: 10001`, `allowPrivilegeEscalation: false`, `readOnlyRootFilesystem` lorsque compatible, `seccompProfile: RuntimeDefault`.
- **Résilience** : `initContainer` busybox pour attendre PostgreSQL, RabbitMQ et Redis ; `RollingUpdate` (`maxUnavailable: 0`, `maxSurge: 1`) sur les services applicatifs.
- **HPA** : ciblage CPU 70 %, minimum 2 et maximum 4 réplicas pour `helpdesk-core` et `api-gateway`.
- **Secrets** : créés impérativement par `deploy.ps1` / GitHub Actions ; `secret.example.yaml` reste un modèle sans valeur réelle.
- **IA** : déployée avec `AI_PROVIDER=mock` pour éviter Ollama dans le cluster et respecter le budget RAM local.

---

## 4. Déploiement local (Minikube)

### Prérequis

- Docker Desktop démarré (driver Docker de Minikube).
- `minikube`, `kubectl` et `docker` disponibles dans le `PATH`.
- PowerShell 5.1 minimum ; les scripts n'utilisent pas `pwsh`.
- Environ **5 Go de RAM** réservés à Minikube.

### Commandes

```powershell
# Build des images, démarrage Minikube, secrets, apply et attente des rollouts
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\deploy.ps1

# Relancer uniquement le déploiement avec des images déjà chargées
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\deploy.ps1 -SkipBuild -SkipMinikubeStart

# Vérifier le cluster
kubectl get all -n helpdesk-ai
kubectl get hpa -n helpdesk-ai
```

L'Ingress est publié sur `http://helpdesk.local` via l'IP Minikube (`minikube ip`). Pour un accès local sans modifier le fichier `hosts`, utiliser le port-forward du script de smoke.

### Smoke tests

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\smoke.ps1
```

Le script :

1. démarre un `kubectl port-forward` vers le contrôleur Ingress ;
2. attend un `200` sur `/` avec `Host: helpdesk.local` ;
3. exécute `mvn -f tests/acceptance/pom.xml test` avec `app.baseUrl` et `app.hostHeader` ;
4. vérifie le frontend, le health check du core et le refus d'identifiants invalides sur la gateway.

### Nettoyage

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\teardown.ps1
```

---

## 5. CI/CD

### Jenkins local

Le service `jenkins` du profil `ci` utilise `infrastructure/jenkins/Dockerfile` et expose le socket Docker. Le `Jenkinsfile` enchaîne :

1. tests Maven des trois services Java ;
2. contrôles et tests Next.js ;
3. tests `pytest` de l'AI Platform ;
4. builds d'images Docker ;
5. smoke tests conditionnels si `SMOKE_BASE_URL` est défini.

```powershell
docker compose --profile ci up --build -d
# Jenkins : http://localhost:8085 (JENKINS_PORT)
docker compose --profile ci down
```

### GitHub Actions

`.github/workflows/ci.yml` s'exécute sur `push` et `pull_request` vers `main` / `develop` :

- **backend** : matrice `helpdesk-core`, `api-gateway`, `notification-service` (`mvn -B test`) ;
- **frontend** : `npm ci`, checks, typecheck, tests et build ;
- **ai-platform** : installation des dépendances et `pytest` ;
- **build-images** : publication GHCR (`sha-<commit>`, semver, `latest` sur `main`) ;
- **deploy-k8s** (sur `main` / tags `v*`) : Minikube éphémère, secrets, apply, rollouts, port-forward Ingress, tests `@smoke`, diagnostics en cas d'échec.

---

## 6. Preuves de validation locale

Validation effectuée sur le poste de développement (Windows + Docker Desktop + Minikube) :

- `deploy.ps1` : images buildées et chargées, namespace et secrets créés, 25 objets Kubernetes appliqués, **tous les rollouts terminés**.
- Pods observés : frontend 2/2, core 2/2, gateway 2/2, notification 1/1, ai-platform 1/1, PostgreSQL, Redis, RabbitMQ et Mailpit `Running`.
- `kubectl get hpa` : `helpdesk-core` et `api-gateway` pilotés par Metrics Server ; montée transitoire à 3 réplicas observée sur la gateway.
- `smoke.ps1` : **1 scénario `@smoke` réussi, 0 échec** via l'Ingress (`frontend` 200, core `/actuator/health` 200 + `UP`, login invalide 400/401).
- `kubectl apply -k infrastructure/kubernetes` : rendu Kustomize valide (25 objets).
- `docker compose --profile ci config --quiet` : configuration Compose valide.

### Incident réel corrigé pendant la validation

1. **CRLF dans le script d'initialisation PostgreSQL** : le ConfigMap contenait `\r\n`, ce qui provoquait `bad interpreter: /bin/bash^M`. Correctifs :
   - ajout de `.gitattributes` avec `*.sh text eol=lf` ;
   - normalisation des scripts shell en LF ;
   - normalisation du fichier temporaire dans `deploy.ps1` avant `kubectl create configmap`.
2. **Variables de port non résolues** : Spring interprétait `${HELPDESK_CORE_PORT:8082}` comme valeur littérale dans le cluster. Les variables `HELPDESK_CORE_PORT`, `NOTIFICATION_SERVICE_PORT` et `API_GATEWAY_PORT` sont désormais définies explicitement dans les Deployments.
3. **HTTP/2 Java vers Next.js à travers l'Ingress** : `HttpClient` négociait `h2c` et l'upstream Next.js fermait la connexion (`502`). Le client de test force désormais **HTTP/1.1**, ce qui aligne le test sur le comportement réel du navigateur via NGINX.

---

## 7. Limites connues

- Cluster **mono-nœud** Minikube : démonstration pédagogique, pas de haute disponibilité réelle.
- Images applicatives **locales** (`helpdesk/*:phase10`) chargées avec `minikube image load` ; GHCR est publié par la CI mais le déploiement éphémère reconstruit ses propres images pour rester autonome.
- IA en mode `mock` dans Kubernetes pour préserver la RAM ; Ollama reste disponible via le profil Compose `ai`.
- Secrets Kubernetes encodés en base64, non chiffrés au repos par défaut ; ne jamais commiter de vrai secret.
- Le pipeline Jenkins local n'est pas exécuté par la validation actuelle ; il est prêt à être lancé avec Docker Desktop et le profil `ci`.
