# Guide Docker & Docker Compose — HelpDesk AI (Ateliers 4 & 5)

## 1. Préparation initiale (100 % local)

Copier `.env.example` vers `.env` et remplacer chaque placeholder `<replace_with_...>` par un mot de passe local dédié (jamais réutilisé en production, jamais commité dans Git) :

```powershell
Copy-Item .env.example .env
```

---

## 2. Démarrage par profils (optimisé 16 Go RAM)

- **Infrastructure socle uniquement** (`postgres`, `redis`, `rabbitmq`, `mailpit` — ~0,7 Go RAM) :
  ```powershell
  docker compose --profile infra up -d
  ```
- **Pile applicative complète Core** (`infra` + `helpdesk-core` + `api-gateway` + `nextjs-app` + `nginx` — ~2,3 Go RAM) :
  ```powershell
  docker compose --profile core up --build -d
  ```
- **Vérifier la configuration résolue :**
  ```powershell
  docker compose --profile core config
  ```

---

## 3. Inspection, Logs et Sécurité (Ateliers 4 & 5)

- **État des services et healthchecks :**
  ```powershell
  docker compose ps
  ```
- **Consulter les logs en direct :**
  ```powershell
  docker compose logs -f helpdesk-core api-gateway nginx
  ```
- **Inspecter la taille et l'historique des couches (Atelier 4) :**
  ```powershell
  docker image ls
  docker history helpdesk-ai-helpdesk-core
  docker image inspect helpdesk-ai-helpdesk-core --format "{{.Config.User}}"
  # Résultat attendu : 10001:10001 (exécution non-root)
  ```
- **Vérifier PostgreSQL depuis le réseau interne :**
  ```powershell
  docker compose exec postgres pg_isready -U helpdesk_admin -d helpdesk_ai
  ```

---

## 4. Vérification de persistance & Arrêt sûr

- **Arrêter les conteneurs en conservant les données (volumes nommés préservés) :**
  ```powershell
  docker compose --profile core down
  ```
  Au redémarrage (`docker compose --profile core up -d`), les utilisateurs, tickets et schémas PostgreSQL sont toujours présents.
- **Attention :** `docker compose --profile core down -v` **supprime définitivement** les volumes `donnees_postgres`, `donnees_redis` et `donnees_rabbitmq`.

---

## 5. Accès locaux après démarrage (`--profile core`)

- **Application & API unifiée (via NGINX)** : `http://localhost:8080`
- **API Gateway direct** : `http://localhost:8081/actuator/health`
- **Swagger / OpenAPI (`helpdesk-core` via NGINX)** : `http://localhost:8080/swagger-ui.html`
- **RabbitMQ Management UI** : `http://localhost:15672`
- **Mailpit UI (simulation e-mail locale)** : `http://localhost:8025`
