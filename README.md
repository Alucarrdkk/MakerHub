# MakerHub

Application web de gestion des stocks assistée par un agent IA : suivi des stocks, prévision des
ruptures et préparation des bons de commande fournisseurs.

## Lancer l'application

Seul prérequis : **Docker Desktop**.

1. Copier `.env.example` en `.env` et y placer une clé API (Claude ou Gemini) pour l'assistant IA.
2. Lancer :

```bash
docker compose up --build
```

3. Ouvrir http://localhost:4200

| Service | Adresse |
|---|---|
| Interface | http://localhost:4200 |
| Documentation de l'API (Swagger) | http://localhost:8080/swagger-ui.html |

Sans clé API, toute l'application fonctionne sauf l'assistant IA.

## Comptes de démonstration

| Rôle | Identifiant | Mot de passe |
|---|---|---|
| Magasinier | `magasinier` | `magasinier123` |
| Responsable (gère aussi les comptes) | `responsable` | `responsable123` |

## Organisation du projet

| Dossier | Rôle |
|---|---|
| `database/` | Schéma et données de démonstration (scripts SQL exécutés automatiquement) |
| `backend/` | API REST — Java, Spring Boot |
| `frontend/` | Interface — Angular, Angular Material |
| `docs/` | Documentation : architecture, règles de calcul, parcours de démonstration |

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
