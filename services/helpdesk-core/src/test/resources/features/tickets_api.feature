# language: fr
@api
Fonctionnalité: Gestion des tickets HelpDesk via l'API

  Contexte:
    Soit une base de tickets réinitialisée
    Et un employé authentifié nommé "Sara Alaoui" avec l'email "sara@helpdesk.local"

  Scénario: Création réussie d'un ticket par un employé
    Quand l'employé soumet un ticket intitulé "Panne VPN récurrente" de catégorie "NETWORK" et priorité "HIGH"
    Alors le ticket est créé avec succès et le statut "OPEN"
    Et la liste des tickets de l'employé contient 1 ticket

  Scénario: Refus d'accès non authentifié aux tickets
    Quand un visiteur anonyme consulte la liste des tickets
    Alors l'accès est refusé pour défaut d'authentification

  Scénario: Refus de création d'un ticket avec un titre trop court
    Quand l'employé soumet un ticket intitulé "Bug" de catégorie "SOFTWARE" et priorité "LOW"
    Alors la demande est rejetée pour données invalides
