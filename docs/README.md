# Documentation de MakerHub

Point d'entrée de la documentation. Chaque document répond à une question précise : choisissez selon
ce que vous cherchez.

> **Version courte à lire en premier** : [MakerHub-documentation.pdf](MakerHub-documentation.pdf) (13 pages) —
> le projet, les rôles, l'architecture, les calculs, l'IA, la sécurité, les tests et le lancement, en résumé illustré.

## Je veux lancer l'application

| Document | Contenu |
|---|---|
| [README du projet](../README.md) | Prérequis (Docker), lancement, comptes de démonstration, droits par rôle |
| [Base de données](../database/README.md) | Migrations Flyway, données de démonstration et comment les recréer |

## Je veux comprendre comment c'est construit

| Document | Contenu |
|---|---|
| [Vue d'ensemble de l'architecture](architecture/vue-d-ensemble.md) | Conteneurs, couches, paquets, parcours d'une requête, sécurité, où vivent les règles, choix techniques |
| [Modèle de données](modele-de-donnees.md) | Tables et relations, contraintes, cycle de vie d'un bon de commande, types de notifications |
| [Règles de calcul](regles-de-calcul.md) | Toutes les formules (prévision, statuts, quantité proposée, seuil d'approbation) avec exemples chiffrés |
| [Assistant IA et rapport hebdomadaire](architecture/assistant-ia.md) | Conception détaillée de l'étape 8 : outils, consignes, garde-fous, configuration du LLM |
| [Approbation des bons](architecture/approbation-des-bons.md) | Conception détaillée de l'étape 8b : seuil, statut « à approuver », rôles, notifications ciblées |

### Décisions d'architecture (ADR)

Chaque ADR explique un choix : contexte, décision, alternatives écartées, conséquences.

| ADR | Décision |
|---|---|
| [0001](adr/0001-ia-par-outils-plutot-que-sql-libre.md) | L'IA passe par des outils métier, jamais par du SQL libre |
| [0002](adr/0002-historique-de-conversation-cote-client.md) | Historique de conversation géré côté client |
| [0003](adr/0003-donnees-du-rapport-calculees-en-java.md) | Données du rapport hebdomadaire calculées en Java, rédaction par le modèle |
| [0004](adr/0004-choix-et-bascule-des-modeles.md) | Choix des modèles (Claude / Gemini) ; depuis l'étape 9, choix du fournisseur à chaque question |
| [0005](adr/0005-approbation-au-dela-d-un-seuil.md) | Validation par le responsable au-delà d'un seuil de montant |

Les autres choix structurants (Angular Material au lieu de PrimeNG, JWT sans session, Flyway, monorepo)
sont justifiés dans la [vue d'ensemble](architecture/vue-d-ensemble.md#8-principales-décisions-techniques).

## Je prépare la défense orale

| Document | Contenu |
|---|---|
| [Parcours de démonstration](parcours-de-demo.md) | Scénario de 10 à 15 minutes, pas à pas : quoi faire, quoi montrer, quoi dire |
| [Questions de défense](questions-de-defense.md) | Questions probables du jury et réponses argumentées, limites connues |

Ordre de lecture conseillé pour quelqu'un qui découvre le projet : README du projet →
vue d'ensemble → modèle de données → règles de calcul → parcours de démonstration.

## Je veux modifier le code

- Conventions de code, règles métier de référence et commandes utiles : [`CLAUDE.md`](../CLAUDE.md) à la racine.
- Documentation de l'API, testable dans le navigateur : http://localhost:8080/swagger-ui.html
  (application lancée).
