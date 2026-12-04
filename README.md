# MakerHub

Application web de gestion des stocks assistée par un agent IA : suivi des stocks, prévision des
ruptures et préparation des bons de commande fournisseurs.

## Lancer l'application

Seul prérequis : **Docker Desktop**.

1. Copier `.env.example` en `.env` et y placer une clé API pour l'assistant IA : `ANTHROPIC_API_KEY`
   (Claude), `GEMINI_API_KEY` (Gemini), ou les deux. Avec les deux clés, on choisit le modèle à chaque
   question sur la page Assistant ; `AI_PROVIDER` ne fixe que le choix par défaut (Claude si absent).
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
| Valider un bon jusqu'à 500 € (seuil réglable, `ORDER_APPROVAL_THRESHOLD`) | oui | oui |
| Bon au-delà du seuil | le soumet à approbation | l'approuve, le refuse ou le valide directement |
| Annuler un bon validé | non | oui |
| Créer, modifier, supprimer un fournisseur | non (consultation) | oui |
| Gérer les comptes utilisateurs | non | oui |

## Organisation du projet

| Dossier | Rôle |
|---|---|
| `database/` | Schéma et données de démonstration (scripts SQL exécutés automatiquement) |
| `backend/` | API REST — Java, Spring Boot |
| `frontend/` | Interface — Angular, Angular Material |
| `docs/` | Documentation : architecture, règles de calcul, parcours de démonstration |

Pour une vue d'ensemble rapide : **[docs/MakerHub-documentation.pdf](docs/MakerHub-documentation.pdf)**
(13 pages illustrées). Toute la documentation détaillée (architecture, modèle de données, règles de calcul,
parcours de démonstration, questions de défense) est indexée dans **[docs/README.md](docs/README.md)**.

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
