# Vue d'ensemble de l'architecture

Ce document explique comment MakerHub est construit, de la page Angular jusqu'à la base PostgreSQL.
Les détails de l'assistant IA et du circuit d'approbation sont dans leurs propres documents
([assistant-ia.md](assistant-ia.md), [approbation-des-bons.md](approbation-des-bons.md)) ; les tables dans
le [modèle de données](../modele-de-donnees.md) ; les formules dans les [règles de calcul](../regles-de-calcul.md).

---

## 1. Les conteneurs et leurs échanges

L'application est un **monolithe en trois conteneurs**, lancés ensemble par `docker compose up --build`
(`docker-compose.yml` à la racine).

```mermaid
flowchart LR
    user([Magasinier / Responsable<br/>navigateur])

    subgraph docker[docker compose]
        front["frontend<br/>nginx + Angular 22<br/>port 4200 → 80"]
        api["backend<br/>Spring Boot 4.1 / Java 25<br/>port 8080"]
        db[("db<br/>PostgreSQL 17<br/>port 5432<br/>volume makerhub-db")]
    end

    llm["Fournisseurs de LLM<br/>Anthropic (Claude) et/ou<br/>Google (Gemini)"]

    user -- "HTTP : pages, JS, CSS" --> front
    user -- "HTTP /api/... + jeton JWT" --> front
    front -- "proxy /api/ → backend:8080" --> api
    api -- "JDBC (JPA / Hibernate)<br/>Flyway au démarrage" --> db
    api -- "HTTPS (Spring AI)<br/>assistant et rapport,<br/>fournisseur choisi par question" --> llm
```

| Conteneur | Rôle | Fichiers clés |
|---|---|---|
| `frontend` | nginx sert l'application Angular compilée et **relaie `/api/`** vers le backend : le navigateur ne parle qu'à une seule adresse, donc **pas de CORS** à configurer. | `frontend/Dockerfile`, `frontend/nginx.conf` |
| `backend` | API REST, règles métier, sécurité, PDF, tâches planifiées, appels au LLM. | `backend/Dockerfile`, `application.yaml` |
| `db` | PostgreSQL 17, données dans le volume `makerhub-db` (supprimé par `docker compose down -v`). | `database/migrations`, `database/seed` |

En développement, on peut lancer la base seule (`docker compose up -d db`), le backend avec
`./mvnw spring-boot:run` et le front avec `npm start` (le fichier `proxy.conf.json` joue alors le rôle de nginx).

Le LLM est le **seul service externe**. Sans clé API, toute l'application fonctionne ; seuls l'assistant
et le rapport hebdomadaire répondent « non configuré » (HTTP 503).

---

## 2. Les couches du backend

Chaque fonctionnalité suit le même chemin, toujours dans le même ordre :

```mermaid
flowchart LR
    http[Requête HTTP<br/>JSON] --> c[XxxController<br/>reçoit / renvoie des DTO]
    c --> s[XxxService<br/>règles, transactions]
    s --> r[XxxRepository<br/>Spring Data JPA]
    r --> e[Entité Xxx<br/>protège ses invariants]
    e --> pg[(PostgreSQL)]
    s -. "XxxMapper<br/>entité → DTO" .-> c
```

| Couche | Responsabilité | Ce qu'elle ne fait jamais |
|---|---|---|
| **Controller** | Lit la requête, valide le corps (`@Valid`, Bean Validation), appelle **un** service, renvoie un **DTO** (`record` dans `dto/`). | Aucune logique métier ; n'expose jamais une entité. |
| **Service** | Orchestration et règles qui touchent plusieurs objets ; ouvre la **transaction** (`@Transactional`) ; lève des exceptions métier. | Ne connaît pas HTTP (pas de code de statut). |
| **Repository** | Accès aux données (méthodes Spring Data, requêtes JPQL ou SQL natif agrégées, verrous). | Pas de règle métier. |
| **Entité** | Correspond à une table. Les entités sensibles **gardent leurs règles** : `PurchaseOrder` n'a aucun setter, chaque changement de statut passe par une méthode qui vérifie qu'il est permis. | — |
| **Mapper** | Classe statique écrite à la main (`ProductMapper`, `PurchaseOrderMapper`…) qui construit le DTO. | — |

Conventions : injection par constructeur, pas de Lombok, `record` pour les DTO, code en anglais et
commentaires en français.

---

## 3. Les paquets du backend (`be.makerhub`)

Un paquet par fonctionnalité ; le frontend a un dossier `features/` miroir.

| Paquet | Rôle | Classes à connaître |
|---|---|---|
| `auth` | Connexion (`POST /api/auth/login`) et utilisateur courant (`GET /api/auth/me`). | `AuthService` |
| `security` | JWT, filtre, règles d'accès par route, réponses 401/403. | `SecurityConfig`, `JwtService`, `JwtAuthenticationFilter`, `SecurityErrorHandler` |
| `user` | Comptes utilisateurs (responsable uniquement). | `UserService`, `Role` |
| `supplier` | Fournisseurs (nom, contact, délai de livraison). | `SupplierService` |
| `product` | Catalogue (stock, seuil, conditionnement, prix). | `ProductService`, `ProductRepository.addToStock` |
| `stock` | Mouvements d'entrée / sortie : **seul chemin qui modifie le stock**. | `StockMovementService.recordMovement` |
| `forecast` | Prévision des ruptures, calculée à la demande (rien n'est stocké). | `ForecastCalculator`, `ForecastService` |
| `order` | Bons de commande, propositions automatiques, approbation, réception, PDF. | `PurchaseOrder`, `PurchaseOrderService`, `OrderProposalService`, `OrderQuantityCalculator`, `PurchaseOrderApprovalService`, `ReceptionService`, `PurchaseOrderPdfService` |
| `notification` | Alertes métier, vérification quotidienne. | `NotificationService`, `NotificationCheckService`, `NotificationMessages` |
| `dashboard` | Assemblage des services existants en une réponse. | `DashboardService` |
| `ai` | Assistant IA : accès au modèle, consignes, outils. | `AiClient`, `AssistantService`, `AssistantPrompts`, `tool/AssistantTools` |
| `report` | Rapport hebdomadaire rédigé par l'IA. | `WeeklyReportFactsService`, `WeeklyReportService`, `WeeklyReportScheduler` |
| `common` | Transverse : erreurs, pagination, horloge, Swagger, formats français. | `GlobalExceptionHandler`, `ApiError`, `ClockConfig`, `OpenApiConfig` |

Dépendances orientées dans un seul sens, sans cycle : par exemple `stock → notification`,
`order → forecast → product`, `notification.NotificationCheckService → (forecast, order, notification)`.

---

## 4. Organisation du frontend (`frontend/src/app`)

| Dossier | Contenu |
|---|---|
| `core/` | Singletons techniques : `auth/auth.service.ts` (jeton dans le `localStorage`), `auth.interceptor.ts` (ajoute `Authorization: Bearer …`, déconnecte sur 401), gardes `auth.guard`, `guest.guard`, `role.guard`, stratégie de titre d'onglet. |
| `shared/` | `models/` (interfaces TypeScript, miroir des DTO), `components/` (`page-header`, états chargement / vide / erreur, `confirm-dialog`, `product-picker`, `markdown-view`…), `services/toast.service.ts`, validateurs, utilitaires. |
| `layout/` | Coquille de l'application : barre latérale (`menu.ts` décrit les entrées et les rôles), cloche de notifications. |
| `features/<nom>/` | Une page par fonctionnalité, chargée à la demande (`loadComponent` dans `app.routes.ts`) : `dashboard`, `products`, `stock`, `forecasts`, `orders`, `suppliers`, `notifications`, `assistant`, `reports`, `users`, `login`. Chaque page a son service HTTP (appels relatifs `/api/...`). |

Composants **standalone** et **signaux** Angular ; Angular Material (thème Material 3) ; tout le style
dans `src/styles/` (couleurs dans `_tokens.scss`). Police et icônes embarquées : la démo fonctionne hors ligne
(sauf l'IA).

Le front **masque** les boutons non autorisés (`availableActions` dans `shared/models/purchase-order.ts`,
entrées de menu filtrées par rôle), mais c'est **le serveur qui décide** : un bouton affiché à tort recevrait 403 ou 409.

---

## 5. Parcours d'une requête authentifiée

Exemple : le magasinier clique sur « Valider le bon ».

```mermaid
sequenceDiagram
    autonumber
    participant B as Navigateur (Angular)
    participant N as nginx
    participant F as JwtAuthenticationFilter
    participant S as SecurityConfig
    participant C as PurchaseOrderController
    participant A as PurchaseOrderApprovalService
    participant E as PurchaseOrder (entité)
    participant DB as PostgreSQL
    participant H as GlobalExceptionHandler

    B->>N: POST /api/purchase-orders/42/validate<br/>Authorization: Bearer (jeton JWT)
    N->>F: relais vers backend:8080
    F->>F: signature HS256 + expiration valides ?
    F->>DB: recharge l'utilisateur (rôle à jour)
    F->>S: utilisateur authentifié
    S->>S: route autorisée pour ce rôle ?<br/>sinon 403 (SecurityErrorHandler)
    S->>C: appel du contrôleur
    C->>A: validate(42, "magasinier")
    A->>DB: SELECT … FOR UPDATE (verrou du bon)
    A->>E: validate(utilisateur, instant, livraison prévue, seuil)
    E-->>A: OK, ou exception métier
    A-->>C: PurchaseOrderDetail (DTO)
    C-->>B: 200 + JSON
    Note over E,H: Exception levée → GlobalExceptionHandler<br/>la traduit en code HTTP + ApiError JSON
```

Points clés :

- **Le jeton** (JWT signé HS256, 480 minutes de validité) ne contient que le nom d'utilisateur. Le filtre
  **recharge l'utilisateur en base** à chaque requête : un rôle modifié ou un compte supprimé est pris en compte
  immédiatement.
- **Aucune session** côté serveur (`SessionCreationPolicy.STATELESS`) ; CSRF désactivé car le jeton voyage
  dans un en-tête, pas dans un cookie.
- **Toutes les erreurs ont le même format JSON** (`ApiError` : `status`, `message`, éventuellement les erreurs
  par champ). Les refus de Spring Security (avant le contrôleur) passent par `SecurityErrorHandler` ; tout le
  reste par `GlobalExceptionHandler`.

| Code | Quand | Origine |
|---|---|---|
| 400 | Corps invalide (`@Valid`), JSON mal formé, paramètre d'URL incorrect | `MethodArgumentNotValidException`, `InvalidRequestException` |
| 401 | Pas de jeton / jeton expiré ; mauvais identifiants au login | `SecurityErrorHandler`, `BadCredentialsException` |
| 403 | Rôle insuffisant pour la route ; validation d'un bon au-delà du seuil par un magasinier | `SecurityErrorHandler`, `ForbiddenActionException` |
| 404 | Ressource introuvable | `ResourceNotFoundException` |
| 409 | Règle métier violée (statut, stock insuffisant…), contrainte de base, conflit de verrou | `BusinessRuleException`, `DataIntegrityViolationException`, `PessimisticLockingFailureException` |
| 422 | IA : refus du modèle ou question trop vaste (trop d'appels d'outils) | `AiException` |
| 502 / 503 / 504 | IA : erreur du fournisseur / IA non configurée / échéance de 90 s dépassée | `AiException` |
| 500 | Erreur imprévue (journalisée, sans détail technique pour le client) | `handleUnexpected` |

---

## 6. Où chaque règle importante est appliquée

| Règle | Où | Comment c'est garanti |
|---|---|---|
| Le stock ne change **que** par un mouvement | `StockMovementService.recordMovement` | Point d'entrée unique (saisie manuelle **et** réception). `Product.currentStock` est `updatable = false` dans l'entité ; le seul UPDATE est `ProductRepository.addToStock`, appelé par ce service. Le DTO produit ne contient pas de champ stock modifiable. |
| Jamais de stock négatif | `ProductRepository.addToStock` + base | UPDATE atomique `... WHERE current_stock + :delta >= 0` (0 ligne → 409 « Stock insuffisant ») ; `CHECK (current_stock >= 0)` en base. |
| Mouvement immuable | Entité `StockMovement` | Aucun setter, colonnes `updatable = false`, pas de route PUT/DELETE : une erreur se corrige par un mouvement inverse. |
| Statuts et transitions d'un bon | Entité `PurchaseOrder` | Méthodes `validate`, `submitForApproval`, `approve`, `reject`, `withdrawSubmission`, `cancel`, `receive`, `close` : chacune vérifie le statut avant d'agir (sinon 409). `CHECK` de statut en base. |
| Seuil d'approbation | `PurchaseOrder.requiresApproval` + `validate` | Total **strictement** supérieur au seuil → seul un responsable valide (403 sinon). Seuil lu dans `app.orders.approval-threshold`, fourni par le service. |
| Droits par route | `SecurityConfig` | Règles centralisées, vérifiées **avant** la lecture du bon. |
| Deux actions simultanées sur un même bon | `PurchaseOrderService.getOrderForUpdate` | `SELECT … FOR UPDATE` : la seconde attend et voit le statut laissé par la première. |
| Deux générations de propositions simultanées | `OrderProposalService` | Verrou PostgreSQL `pg_advisory_xact_lock(5001)` + verrouillage des bons en préparation. |
| Deux vérifications de notifications simultanées | `NotificationCheckService.checkNow` | Verrou `pg_advisory_xact_lock(7001)` : pas de doublon. |
| Réception tout ou rien | `ReceptionService.receive` | Une transaction : lignes, statut et mouvements `IN` enregistrés ensemble ou pas du tout ; mouvements triés par id produit (pas d'interblocage). |
| Formules de prévision et de quantité | `ForecastCalculator`, `OrderQuantityCalculator` | Classes pures (sans Spring ni base), constantes regroupées, testées unitairement. |
| L'IA ne fait que lire (et préparer un brouillon) | `ai/tool/AssistantTools` | 9 outils, 8 en lecture, 1 seul en écriture (`prepareDraftOrder` → brouillon). Aucun SQL généré par le modèle. |

---

## 7. Droits par rôle

Vérifiés par le serveur (`SecurityConfig` pour les routes, entité `PurchaseOrder` pour le montant).

| Action | Magasinier | Responsable |
|---|:-:|:-:|
| Consulter tableau de bord, produits, fournisseurs, stock, prévisions, bons, rapports | oui | oui |
| Créer / modifier / supprimer un produit | oui | oui |
| Enregistrer un mouvement de stock | oui | oui |
| Créer / modifier / supprimer un fournisseur | non (consultation) | oui |
| Générer les propositions, gérer un brouillon | oui | oui |
| Valider un bon **≤ seuil** (500 € par défaut) | oui | oui |
| Valider un bon **> seuil** | non : il le **soumet** | oui (valider = approuver) |
| Retirer sa demande d'approbation | oui | (autorisé par le serveur, bouton non affiché) |
| Approuver / refuser un bon soumis | non | oui |
| Annuler un bon validé | non | oui |
| Réceptionner, solder, exporter en PDF | oui | oui |
| Assistant IA, générer le rapport hebdomadaire | oui | oui |
| Gérer les comptes utilisateurs | non | oui |
| Notifications visibles | communes + celles du rôle `MAGASINIER` | communes + celles du rôle `RESPONSABLE` |

---

## 8. Principales décisions techniques

| Décision | Pourquoi | Alternative écartée |
|---|---|---|
| **Monolithe** Spring Boot + Angular, un seul dépôt (`database/`, `backend/`, `frontend/`, `docs/`) | Un seul développeur, un seul déploiement, une seule version à défendre. Les dossiers séparent déjà les responsabilités. | Microservices, files de messages : aucun besoin réel de mise à l'échelle séparée. |
| **Angular Material** au lieu de PrimeNG | Depuis la version 18, PrimeNG exige une clé de licence (bandeau « Invalid PrimeUI License » sans clé). Material est sous licence MIT et maintenu par l'équipe Angular. Écart assumé par rapport au cahier des charges. | PrimeNG (licence), composants faits main (trop long). |
| **JWT sans session** | API sans état : chaque requête porte sa preuve, rien à stocker côté serveur, adapté à une SPA. Le rôle est relu en base à chaque requête, ce qui compense l'impossibilité de « révoquer » un jeton. | Session HTTP + cookie (CSRF à gérer), OAuth2 / Keycloak (disproportionné pour deux rôles). |
| **Flyway**, Hibernate en `validate` | Le schéma est versionné (`V1` à `V8`), rejouable, identique partout ; Hibernate vérifie seulement que les entités correspondent. Contraintes `CHECK` en base : les règles tiennent même hors application. | `ddl-auto=update` (schéma implicite, non maîtrisé). |
| **Données de démo reconstituées à rebours** (`R__demo_data.sql`) | Trois ans d'historique cohérent (stock final exact, jamais négatif), déterministe, daté par rapport au jour de création. Voir [database/README.md](../../database/README.md). | Jeu de données figé (prévisions « mortes » après quelques jours). |
| **IA par outils**, jamais de SQL libre | Le modèle ne voit que ce que les services exposent ; les règles métier et les droits s'appliquent. [ADR 0001](../adr/0001-ia-par-outils-plutot-que-sql-libre.md). | Text-to-SQL (injection, fuite de données, contournement des règles). |
| **Deux fournisseurs de LLM** disponibles en même temps (Spring AI) | L'utilisateur choisit Claude ou Gemini **à chaque question** (sélecteur de la page Assistant, champ `provider`), sans redémarrage ; `AI_PROVIDER` ne fixe que le fournisseur par défaut (sélection initiale, rapport hebdomadaire). Un fournisseur sans clé est grisé. [ADR 0004](../adr/0004-choix-et-bascule-des-modeles.md). | Dépendance à un seul fournisseur ; bascule par `.env` et redémarrage (choix initial de l'étape 8). |
| **Seuil d'approbation par bon** | Le magasinier reste autonome au quotidien, le responsable n'intervient que pour les gros montants. [ADR 0005](../adr/0005-approbation-au-dela-d-un-seuil.md). | Approbation systématique (bloquant) ou aucune. |
| **Prévisions calculées à la demande** | Toujours à jour, aucune donnée dérivée à synchroniser. Deux requêtes agrégées pour tous les produits. | Table de prévisions recalculée (risque d'incohérence). |
| **Testcontainers** pour les tests d'intégration | Tests contre un vrai PostgreSQL 17 avec les vraies migrations et le vrai seed. | H2 en mémoire (dialecte différent, contraintes non identiques). |
