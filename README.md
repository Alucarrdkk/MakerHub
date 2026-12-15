# Prévistock

> Nom de code du dépôt : **MakerHub**. Seul le nom affiché a changé (étape 18) : le paquet Java `be.makerhub`,
> la base `makerhub` et les conteneurs gardent l'ancien nom, invisible pour l'utilisateur.

Application web de gestion des stocks assistée par un agent IA : suivi des stocks, prévision des
ruptures et préparation des bons de commande fournisseurs.

## Lancer l'application

Seul prérequis : **Docker Desktop**.

1. Copier `.env.example` en `.env` et y placer une clé API pour l'assistant IA : `ANTHROPIC_API_KEY`
   (Claude), `GEMINI_API_KEY` (Gemini), ou les deux. Avec les deux clés, le responsable choisit le
   fournisseur utilisé par toute l'application dans la page Paramètres ; `AI_PROVIDER` ne fixe que le choix
   de départ (Claude si absent).
2. Lancer :

```bash
docker compose up --build
```

3. Ouvrir http://localhost:4200

| Service | Adresse |
|---|---|
| Interface | http://localhost:4200 |
| Documentation de l'API (Swagger) | http://localhost:8080/swagger-ui.html |

Sans clé API, toute l'application fonctionne sauf l'assistant IA et le rapport hebdomadaire
(ils répondent « non configuré »).

> **Configuration de démonstration.** Sans `JWT_SECRET` dans `.env`, les jetons de connexion sont signés
> avec une clé de développement connue (un avertissement s'affiche au démarrage du backend), et la base
> est exposée sur le port 5432 avec les identifiants `makerhub` / `makerhub`. Pour un vrai déploiement,
> définir `JWT_SECRET` (au moins 32 caractères aléatoires) et des identifiants de base propres.

## Comptes de démonstration

| Rôle | Identifiant | Mot de passe |
|---|---|---|
| Magasinier | `magasinier` | `magasinier123` |
| Responsable (gère aussi les comptes) | `responsable` | `responsable123` |

### Qui peut faire quoi

Les droits sont vérifiés par le serveur, pas seulement masqués dans l'interface.

| Action | Magasinier | Responsable |
|---|:-:|:-:|
| Produits, mouvements de stock, prévisions, assistant IA, rapports | oui | oui |
| Brouillons, propositions, réception, solde, PDF des bons | oui | oui |
| Valider un bon jusqu'à 500 € (seuil réglable dans la page Paramètres) | oui | oui |
| Bon au-delà du seuil | le soumet à approbation | l'approuve, le refuse ou le valide directement |
| Annuler un bon validé | non | oui |
| Créer, modifier, supprimer un fournisseur | non (consultation) | oui |
| Gérer les comptes utilisateurs | non | oui |
| Régler les paramètres de gestion (seuil d'approbation, marge, couverture, hausse inhabituelle, fournisseur d'IA) | non | oui |
| Consulter le coût total estimé de l'IA (mois en cours, mois précédent, depuis le début) | non | oui |
| Renseigner la fiche de l'entreprise (nom, adresse, TVA imprimés sur les bons de commande) | non | oui |

## Serveur MCP

Prévistock expose un serveur **MCP** (Model Context Protocol) : un assistant IA compatible (Claude Code, Claude Desktop,
MCP Inspector…) peut appeler l'outil **`getProductsToOrder`** (produits à réapprovisionner et quantités proposées,
en **lecture seule**). Adresse : `http://localhost:8080/api/mcp`. Un jeton est obligatoire : le récupérer par
`POST /api/auth/login`, il est valable 8 heures. Exemple avec Claude Code :

```bash
claude mcp add --transport http previstock http://localhost:8080/api/mcp --header "Authorization: Bearer <jeton>"
```

## Organisation du projet

| Dossier | Rôle |
|---|---|
| `database/` | Schéma et données de démonstration (scripts SQL exécutés automatiquement) |
| `backend/` | API REST — Java, Spring Boot |
| `frontend/` | Interface — Angular, Angular Material |

## Développer sans tout reconstruire

```bash
docker compose up -d db
```

```bash
cd backend && ./mvnw spring-boot:run
```

```bash
cd frontend && npm install && npm start
```

## Lancer les tests

```bash
cd backend && ./mvnw test        # Docker doit tourner : base de test PostgreSQL via Testcontainers
```

```bash
cd frontend && npx ng test --watch=false
```

Ces tests n'utilisent ni clé d'IA ni réseau : le modèle y est simulé.

## Évaluer l'assistant (jeu de référence)

Un **jeu de référence** (golden dataset) de 27 questions vérifie le comportement de l'assistant avec un **vrai
modèle** : outils consultés, brouillon créé ou non, faits attendus dans la réponse, refus des questions hors sujet.
Le fichier est `backend/src/test/resources/golden/assistant-golden.json`. La campagne se lance à la demande (appels
payants, clé requise dans `.env`) :

```bash
cd backend && ./mvnw test -Dtest=AssistantGoldenEvaluation -Dgolden=true
```

Par défaut, elle utilise Claude Haiku (`claude-haiku-5-5`) ; `-Dgolden.model=…` change de modèle Claude,
`-Dgolden.provider=google-genai` passe à Gemini. Le rapport (score par catégorie, coût, détail des échecs) est écrit
dans `backend/target/golden-report.md` ; la campagne échoue sous 90 % de réussite (`-Dgolden.threshold=0.9`).
À relancer après tout changement des consignes de l'assistant ou de modèle.
