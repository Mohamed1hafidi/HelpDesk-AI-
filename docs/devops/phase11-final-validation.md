# Phase 11 — Validation finale & support de démonstration

> Statut : **implémenté et validé localement** le 13 décembre 2026, puis **revalidé en conditions live** le 14 décembre 2026.
> Portée : consolidation des preuves de validation, script de contrôle final et runbook de démonstration.

---

## 1. Objectifs

- Rejouer les validations de toutes les couches : backend Java, frontend Next.js, AI Platform, configuration Compose/Kustomize et cluster Minikube.
- Fournir une commande unique pour vérifier le projet avant une démonstration ou une soutenance.
- Documenter un parcours de démonstration reproductible couvrant les 7 ateliers DevOps.
- Rendre explicites les limites et les éléments non rejoués automatiquement.

---

## 2. Matrice de validation

| Couche | Contrôle | Résultat Phase 11 |
|---|---|---|
| Backend | `mvn -B test` — `helpdesk-core` | **37/37** tests réussis |
| Backend | `mvn -B test` — `api-gateway` | **7/7** tests réussis |
| Backend | `mvn -B test` — `notification-service` | **3/3** tests réussis |
| Frontend | `npm run check` | Réussi |
| Frontend | `npm run typecheck` | Réussi |
| Frontend | `npm test` (`node:test`) | **4/4** tests réussis |
| Frontend | `npm run build` | Build Next.js réussi (7 pages) |
| IA | `python -m pytest -q` — `ai-platform` | **8/8** tests réussis |
| Configuration | `kubectl kustomize infrastructure/kubernetes` | **25 objets** rendus |
| Configuration | `docker compose ... config --quiet` | Configuration valide (profils `infra`, `core`, `ai`, `db-dist`, `observability`, `ci`) |
| Kubernetes | Pods du namespace `helpdesk-ai` | Tous `Running` et prêts |
| Kubernetes | Rollouts applicatifs | Terminés |
| Kubernetes | HPA `helpdesk-core` / `api-gateway` | Métriques CPU disponibles, 2 réplicas chacune |
| Kubernetes | `tests/kubernetes/smoke.ps1` | Scénario `@smoke` **1/1** réussi via l'Ingress |

### Détail du scénario `@smoke`

- `GET /` avec `Host: helpdesk.local` → **200** et présence de `HelpDesk`.
- `GET /actuator/health` → **200** et présence de `UP`.
- `POST /api/auth/login` avec des identifiants invalides → **400/401**.

---

## 3. Exécution automatisée

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\validation\final-validation.ps1
```

Le script enchaîne :

1. les tests Maven des trois services Java ;
2. `npm ci`, `check`, `typecheck`, `test` et `build` côté frontend ;
3. `pytest` pour l'AI Platform ;
4. le rendu Kustomize et la validation `docker compose config` ;
5. la vérification des pods, rollouts et HPA Minikube ;
6. le smoke test Cucumber via l'Ingress.

Options utiles :

```powershell
# Validation rapide hors cluster
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\validation\final-validation.ps1 -SkipKubernetes

# Sans reconstruire node_modules
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\validation\final-validation.ps1 -SkipNpmInstall

# Fournir un Maven ou un Python explicite
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\validation\final-validation.ps1 `
  -Maven "C:\chemin\vers\mvn.cmd" `
  -Python "C:\chemin\vers\python.exe"
```

Le script retourne `0` si tous les contrôles passent et `1` en cas d'échec, avec le récapitulatif des erreurs.

---

## 4. Prérequis pour la validation complète

- Docker Desktop démarré pour la validation Compose.
- Minikube démarré et le namespace `helpdesk-ai` déployé :

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\deploy.ps1
```

- `kubectl` configuré sur le contexte `minikube`.
- Java 21 ou supérieur, Maven, Node.js 22+, Python et le virtualenv `services/ai-platform/.venv`.
- Fichier `.env` local pour Compose ; à défaut, le script utilise `.env.example` uniquement pour la validation statique.

---

## 5. Runbook de démonstration

### 5.1 Démonstration locale avec Docker Compose

```powershell
Copy-Item .env.example .env
# Renseigner les mots de passe et secrets locaux dans .env

# Démonstration minimale : HelpDesk + observabilité
docker compose --profile core --profile observability up --build -d

# Démonstration complète avec la plateforme IA
docker compose --profile core --profile ai --profile observability up --build -d
docker compose exec ollama ollama pull qwen2.5:3b
```

Pour éviter le téléchargement du modèle Ollama sur une machine contrainte, définir `AI_PROVIDER=mock` dans `.env` avant le démarrage.

Points d'entrée :

| Composant | URL |
|---|---|
| Application via NGINX | `http://localhost:8080` |
| Grafana | `http://localhost:3001` |
| Mailpit | `http://localhost:8025` |
| Prometheus | `http://localhost:9090` |
| Tempo | `http://localhost:3200` |
| API IA (profil `ai`) | `http://localhost:8084` |

Parcours conseillé (10 à 15 minutes) :

1. **Frontend & RBAC** : créer un compte employé, se connecter, vérifier le dashboard.
2. **Création de ticket** : créer un ticket `NETWORK` / priorité `HIGH` avec une description réaliste.
3. **Traitement** : consulter le détail, l'historique et les commentaires ; vérifier la machine à états.
4. **IA (profil `ai`)** : consulter `http://localhost:8084/api/ai/executions` et l'historique du ticket ; avec `AI_PROVIDER=mock`, vérifier le triage simulé et la revue humaine.
5. **Notifications** : ouvrir Mailpit et constater l'e-mail simulé.
6. **Cache & rate limiting** : recharger les catégories puis observer les métriques Redis/Gateway.
7. **Observabilité** : ouvrir Grafana, vérifier les métriques, les logs Loki et une trace Tempo.
8. **Tests** : lancer le script de validation final ou un scénario `@smoke`.

### 5.2 Démonstration Kubernetes

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\deploy.ps1
minikube ip
```

Ajouter l'IP Minikube dans le fichier `hosts` Windows :

```text
<minikube-ip> helpdesk.local
```

Puis ouvrir `http://helpdesk.local`. Pour vérifier sans modifier le fichier `hosts` :

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\tests\kubernetes\smoke.ps1
kubectl get pods -n helpdesk-ai
kubectl get hpa -n helpdesk-ai
```

L'IA tourne en mode `mock` dans le cluster afin de préserver la RAM ; le parcours fonctionnel reste démontrable.

### 5.3 Démonstration CI/CD

```powershell
docker compose --profile ci up --build -d
# Jenkins : http://localhost:8085
```

Le `Jenkinsfile` rejoue les tests, les builds et le smoke conditionnel. Le workflow GitHub Actions `.github/workflows/ci.yml` décrit la même chaîne avec publication GHCR et Minikube éphémère.

---

## 6. Checklist avant soutenance

- [ ] `.env` local renseigné, aucun secret commité.
- [ ] `final-validation.ps1` exécuté sans erreur (ou `-SkipKubernetes` si le cluster n'est pas nécessaire).
- [ ] Démonstration Compose **ou** Minikube préparée et testée.
- [ ] Compte de démonstration créé et ticket exemple disponible.
- [ ] Mailpit, Grafana et Prometheus accessibles.
- [ ] Captures ou preuves de tests conservées (rapports Maven, `cucumber-report`, logs).
- [ ] Limites connues expliquées : cluster mono-nœud, IA `mock` en K8s, alerting hors périmètre.

---

## 7. Limites et transparence

- **CI distante** : les définitions Jenkins et GitHub Actions sont validées statiquement ; l'exécution Jenkins/GitHub n'est pas rejouée par le script local.
- **Kubernetes** : Minikube mono-nœud, donc pas de haute disponibilité réelle.
- **IA dans le cluster** : mode `mock` pour respecter le budget RAM ; Ollama reste démontrable via le profil Compose `ai`.
- **Sécurité des secrets** : secrets Kubernetes encodés en base64 dans Minikube, non chiffrés au repos par défaut, jamais commités.
- **Dépendances frontend** : au 13 décembre 2026, `npm audit` signale 2 vulnérabilités transitives (1 modérée, 1 élevée) ; elles ne bloquent pas la démonstration locale mais doivent être traitées par une montée de version.
- **Observabilité** : stack mono-nœud à rétention courte, sans alerting ni haute disponibilité.

---

## 8. Validation live avec Ollama réel (14 décembre 2026)

Une exécution complète de la stack Compose avec `AI_PROVIDER=ollama` et le modèle CPU `qwen2.5:3b` a été rejouée sur les 12 sections du parcours end-to-end : santé des 10 services, RBAC, catégories, idempotence et cycle de vie des tickets, triage et assignation IA, notifications API + Mailpit, diagnostic IA/MCP, frontend/NGINX, rate limiting, observabilité et révocation des jetons.

Résultats clés :

- **Parcours live : 12/12 sections réussies**, sans fallback mock.
- **Triage + assignation IA** : ~93 s cumulées ; ticket classé `NETWORK` / `MEDIUM`, assignation automatique déterministe.
- **Diagnostic IA** : ~152 s, **5 outils MCP** invoqués et 3 étapes de remédiation générées ; `requires_human_approval=true`.
- **Tests** : `helpdesk-core` **37/37**, `ai-platform` **8/8** après les changements de configuration.
- **Délais** : `AI_TIMEOUT_SECONDS=360` et `A2A_TIMEOUT_SECONDS=420` (surchargeables via `.env`), calibrés sur la latence CPU mesurée (~163 s pour un diagnostic structuré).
- **Correctifs validés** : une seule exécution de diagnostic par demande (déclenchement via l'outbox uniquement), privilèges de schéma AI corrigés, timeout A2A configurable.

Le mode `mock` reste la valeur par défaut pour la CI et le cluster Kubernetes afin de préserver la RAM ; le profil Compose `ai` permet la démonstration avec inférence réelle.
