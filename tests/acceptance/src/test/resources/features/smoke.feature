# language: fr
@smoke
Fonctionnalité: Fumée post-déploiement Kubernetes

  Scénario: Le frontend, le core et la gateway répondent
    Soit l'URL de base est "http://127.0.0.1:8080" avec l'en-tête Host "helpdesk.local"
    Quand je consulte la page d'accueil
    Alors le statut HTTP est 200
    Et le corps contient "HelpDesk"
    Quand je consulte le health check du core
    Alors le statut HTTP est 200
    Et le corps contient "UP"
    Quand j'appelle la route de connexion avec des identifiants invalides
    Alors le statut HTTP est 400 ou 401
