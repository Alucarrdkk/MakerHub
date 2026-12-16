# Prévistock (dépôt MakerHub) — guide du projet pour Claude

## Objectif

Application web qui aide un **magasinier** à gérer ses stocks et ses commandes fournisseurs, avec un
assistant IA. Cahier des charges : `Projet.docx`. Le projet sera **défendu à l'oral** et transmis à
d'autres personnes : priorité à un code **simple, propre et commenté**.

## Nom

Le logiciel s'appelle **Prévistock** (étape 18) : c'est le seul nom affiché (interface, titre des onglets, PDF,
consignes de l'IA, Swagger, serveur MCP `previstock`). **MakerHub** reste le nom de code technique : dépôt, paquet
`be.makerhub`, classe `MakerHubApplication`, base et conteneurs `makerhub`, migrations déjà appliquées (jamais
modifiées) et commentaires du jeu de démo. Ne pas renommer ces identifiants.

## Périmètre

- Fonctionnalités principales : produits/fournisseurs, mouvements de stock, tableau de bord, prévision
  des ruptures, bons de commande (propositions, validation, PDF), réception (y compris partielle), notifications.
- IA : questions en langage naturel, rapport hebdomadaire, création de bon en brouillon, explication des propositions.
- **Bonus retenu : uniquement l'authentification** (rôles `MAGASINIER` et `RESPONSABLE`).
  Hors périmètre : messagerie interne, e-mails (Spring Mail), lecture de bon de livraison scanné.

## Stack (versions vérifiées à la création)

| Partie | Technologie |
|---|---|
| Backend | Java 25, Spring Boot 4.1.2, Spring Data JPA, Spring Security (JWT), Flyway, springdoc 3.2.0, OpenPDF 3.0.5 |
| IA | Spring AI 2.0.1 — starters Anthropic (Claude) **et** Google GenAI (Gemini), serveur MCP (`spring-ai-starter-mcp-server-webmvc`) |
| Base | PostgreSQL 17 (conteneur Docker) |
| Frontend | Angular 22 (composants standalone), Angular Material 22 (Material 3), SCSS |

> **Écart assumé par rapport au cahier des charges** : celui-ci prévoyait PrimeNG. Depuis sa version 18,
> PrimeNG exige une clé de licence (bandeau « Invalid PrimeUI License » sans clé). Le projet utilise donc
> **Angular Material** (licence MIT, maintenu par l'équipe Angular). Ne pas réintroduire PrimeNG.

## Structure : un dossier racine = une responsabilité

```
database/   schéma (migrations/) et données de démo (seed/) — seule source du schéma
backend/    API REST Spring Boot, paquet racine be.makerhub
frontend/   interface Angular + Angular Material
docs/       support de défense (architecture, formules, parcours de démo) — local uniquement,
            ignoré par Git (.gitignore) : ne jamais le versionner
```

- **Backend** : un paquet par fonctionnalité (`auth`, `user`, `supplier`, `product`, `stock`, `forecast`,
  `order`, `notification`, `dashboard`, `ai`, `report`, `settings`, `company`, `mcp`) + `common` (erreurs, config) et `security` (JWT).
  Organisation interne toujours identique : `XxxController` → `XxxService` → `XxxRepository` → entité `Xxx`,
  avec un sous-paquet `dto/`.
- **Frontend** (`src/app`) : `core/` (auth, interceptor, guards), `shared/` (modèles, composants réutilisables),
  `layout/` (menu), `features/<nom>/` (une page par fonctionnalité, miroir des paquets du backend).
- **Base** : le `pom.xml` embarque `database/migrations` et `database/seed` ; Flyway les exécute au démarrage.

## Commandes

```bash
docker compose up --build            # tout lancer (front :4200, API :8080, base :5432)
docker compose up -d db              # base seule, pour développer
cd backend && ./mvnw spring-boot:run # backend en local
cd backend && ./mvnw test            # tests backend (Docker doit tourner : base de test Testcontainers)
cd backend && ./mvnw test -Dtest=AssistantGoldenEvaluation -Dgolden=true  # évaluation réelle de l'assistant (payante, clé requise)
cd frontend && npm start             # frontend en local (proxy /api -> :8080)
cd frontend && npx ng build          # build frontend
docker compose down -v               # repartir d'une base neuve (données de démo recréées au démarrage)
```

L'historique de démonstration est daté par rapport au jour où la base est créée : avant une démo,
recréer la base (`docker compose down -v` puis `docker compose up`) pour des prévisions parlantes.

Données de démonstration (`database/seed/R__demo_data.sql`, principe détaillé dans `database/README.md`) :
5 fournisseurs, 26 produits et environ trois ans d'historique depuis le 1er janvier N−2 (≈ 6 700 mouvements,
≈ 320 bons reçus, soldés ou annulés), reconstitué en partant du stock actuel et en remontant le temps, de
façon déterministe. Les 30 derniers jours sont un profil fixe pour la démo (une rupture, un critique, des
produits à commander, des hausses inhabituelles) ; deux bons restent ouverts, dont un en retard, et un bon de plus de 500 € attend l'approbation du
responsable (avec sa notification). Le jeu
n'est chargé que dans une base vide (aucun produit) : ne jamais renommer ce fichier, et recréer la base
pour recevoir une nouvelle version. Les tests d'intégration s'appuient sur ces profils.

Swagger : http://localhost:8080/swagger-ui.html — serveur MCP : http://localhost:8080/api/mcp (jeton JWT requis)

## Conventions

- **Code en anglais** (classes, méthodes, variables), **commentaires en français** qui expliquent le *pourquoi*.
  Textes affichés à l'utilisateur en français.
- Clean code : méthodes courtes, noms explicites, une responsabilité par classe, pas de code mort ni de duplication.
- Les contrôleurs ne contiennent aucune logique métier ; ils exposent uniquement des **DTO** (jamais les entités).
- Validation des entrées avec Bean Validation ; erreurs gérées dans un `GlobalExceptionHandler` unique.
- Injection par constructeur. Pas de Lombok (code explicite, plus simple à défendre) ; `record` pour les DTO.
- Schéma : jamais de `ddl-auto` créateur, toujours une nouvelle migration `V<n>__description.sql`.
- Front : composants standalone, signaux, un service HTTP par fonctionnalité, appels relatifs `/api/...`.
- Front, apparence : tout le style passe par `frontend/src/styles/` — couleurs et tailles dans `_tokens.scss`
  (bleu acier `#1F4E79`, barre latérale bleu nuit `#14263A`, accent orange `#E07A1F`, couleurs de statut),
  thème Material dans `_theme.scss`, puis `_base`, `_tables`, `_cards`, `_badges`, `_forms`, `_breakpoints`,
  `_icons`. Aucune couleur en dur dans une page, pas de `::ng-deep` ni de `!important`. Police Inter et
  icônes embarquées (aucun CDN : la démo doit fonctionner hors ligne). Chaque page utilise les composants
  partagés `app-page-header` et les états `shared/components/states` (chargement, vide, erreur) ; le menu
  est décrit dans `layout/menu.ts` ; le titre d'onglet vient du `title` des routes.
- Aucun secret dans le dépôt : clés dans `.env` (modèle : `.env.example`).

## Règles métier

- Le stock (`Product.currentStock`) n'est modifié **que** par la création d'un `StockMovement`.
- Consommation moyenne/jour = sorties des 30 derniers jours ÷ 30.
- Date de rupture estimée = aujourd'hui + stock actuel ÷ consommation moyenne (jours arrondis à l'entier
  inférieur ; pas de date si la consommation est nulle et le stock positif).
- Statut d'un produit (`ForecastStatus`, premier qui correspond) : `OUT_OF_STOCK` (stock = 0) ;
  `CRITICAL` (jours avant rupture < délai du produit) ; `TO_ORDER` (stock ≤ seuil minimum, ou jours avant
  rupture ≤ délai du produit + marge, 7 j par défaut) ; `OK` sinon. Formules : `ForecastCalculator`.
- Les comparaisons se font sur les valeurs exactes ; l'arrondi ne sert qu'à l'affichage. Pour les calculs
  des étapes suivantes, utiliser `ForecastService.calculateAll()` / `calculateFor()` (valeurs non arrondies).
- Délai de livraison (étape 17, V13) : chaque produit porte son délai (`Product.leadTimeDays`, 0 à 365 j,
  obligatoire), **seule valeur utilisée par les calculs** (statuts, quantité proposée, justification, notifications,
  outils de l'IA). Le délai du fournisseur est un **délai habituel** qui pré-remplit seulement le formulaire de création
  d'un produit ; le modifier ne change pas les produits existants. Un bon arrive en une fois : livraison prévue =
  validation (ou approbation) + délai le plus long de ses lignes (`PurchaseOrder.longestLineLeadTimeDays`).
  `PurchaseOrderDetail.leadTimeDays` vaut ce maximum avant validation, puis le délai déduit des dates figées
  (`PurchaseOrder.leadTimeDays(ZoneId)`), stable si un produit change de délai ensuite. Le jeu de démo donne à chaque
  produit le délai de son fournisseur (V13 recopie de même le délai sur une base existante).
- Quantité proposée = consommation moyenne × (délai du produit + couverture, 14 j par défaut) + seuil minimum
  − stock actuel − quantités déjà en commande, arrondie au conditionnement supérieur.
- Situation inhabituelle : consommation des 7 derniers jours > coefficient (1,5 par défaut) × la moyenne sur 30 jours.
- Fiche entreprise (`company`, `CompanyProfileService.current()`, table à une ligne `company_profile`, V11) : **Prévistock est le
  nom du logiciel**, l'entreprise cliente (nom, adresse, TVA, e-mail, téléphone) est saisie par le responsable dans la
  carte « Entreprise » de la page Paramètres (`GET /api/company` pour les deux rôles, `PUT` pour le responsable seul).
  Elle figure sur le PDF des bons (bandeau, carte « Émetteur » ; pied « Généré avec Prévistock »), sous le logo de la barre
  latérale et dans les consignes de l'IA (passée par `AssistantPrompts.safeName` : une donnée, jamais une consigne).
  Valeur d'installation « Mon entreprise » (`needsSetup`) ; la démo pose « Imprim3D » (coordonnées fictives).
  Une installation par entreprise : pas de multi-entreprise dans une même base.
- Paramètres de gestion (`settings`, `AppSettingsService.current()`) : seuil d'approbation, marge « À commander »,
  jours de couverture, coefficient de hausse inhabituelle et fournisseur d'IA vivent dans la table à une ligne `app_settings`
  (V9, V10), seule source de ces valeurs (le fournisseur d'IA retombe sur `AI_PROVIDER` tant qu'il n'est pas choisi). `GET /api/settings` pour les deux
  rôles, `PUT` pour le responsable seul (page `/settings`) ; un changement s'applique immédiatement, sans
  redémarrage. Les fenêtres de 30 j et 7 j restent fixes (cahier des charges).
- Propositions (`OrderProposalService`, calcul dans `OrderQuantityCalculator`) : produits dont la prévision
  n'est pas `OK` ; « déjà en commande » = commandé − reçu des bons `VALIDATED` / `PARTIALLY_RECEIVED` ;
  un produit déjà présent dans un brouillon est ignoré ; un brouillon par fournisseur (le brouillon
  existant est complété). Chaque ligne proposée conserve sa justification chiffrée.
- Bon de commande : seul un `DRAFT` est modifiable ou supprimable ; validation `DRAFT` → `VALIDATED`
  (au moins une ligne, livraison prévue = aujourd'hui + délai le plus long des lignes) ; annulation `VALIDATED` →
  `CANCELLED` (responsable uniquement) ; PDF uniquement pour `VALIDATED`, `PARTIALLY_RECEIVED`, `RECEIVED`,
  `CLOSED` (mise en page aux couleurs de l'application ; seul le PDF montre une TVA **indicative**, voir « TVA » ci-dessous :
  le reste de l'application, seuil compris, reste HTVA). Les règles de statut sont dans l'entité `PurchaseOrder` ; toute écriture passe par
  `PurchaseOrderService.getOrderForUpdate`.
- TVA (étape 16, V12) : chaque produit porte un taux (`VatRate` : 21, 12, 6 ou 0 %, défaut 21, validé par
  `@ValidVatRate`), géré par les deux rôles dans la fiche produit. Le taux est **copié et figé** sur la ligne de bon à sa
  création, comme le prix : changer le taux d'un produit ne modifie pas les bons existants. Le PDF affiche une colonne
  TVA et un récapitulatif par taux (`IndicativeVat` : TVA arrondie une fois par taux, TVAC = HTVA + somme des TVA). La
  TVA est indicative (la facture du fournisseur fait foi) ; aucun montant TVAC n'est calculé ailleurs. Le jeu de démo
  laisse tous les produits à 21 % (`DEFAULT 21` des deux colonnes, gardé car le seed n'insère pas le taux).
- Approbation (`PurchaseOrderApprovalService`, conception : `docs/architecture/approbation-des-bons.md`) :
  seuil lu dans les paramètres de gestion (500 € par défaut, réglable par le responsable).
  Total ≤ seuil : le magasinier valide. Total > seuil (strictement) : le magasinier ne peut que **soumettre**
  (`DRAFT` → `PENDING_APPROVAL`, plus modifiable ; valider renvoie 403) ; un responsable **approuve**
  (→ `VALIDATED`) ou **refuse** avec un motif obligatoire (→ `DRAFT`, motif conservé) ; le magasinier peut
  **retirer** sa demande (→ `DRAFT`) ; soumettre et retirer ne sont pas réservés à un rôle côté serveur,
  l'interface les propose au magasinier. Le responsable peut valider directement un bon au-delà du seuil.
  Un produit d'un bon `PENDING_APPROVAL` est ignoré par les propositions, comme celui d'un brouillon.
- Réception (`ReceptionService`) : sur un bon `VALIDATED` ou `PARTIALLY_RECEIVED` ; quantité reçue ≤ reste
  à recevoir (un surplus se saisit par un mouvement manuel) ; chaque ligne reçue crée un mouvement `IN`
  « Réception du bon … » via `StockMovementService.recordMovement` ; tout ou rien dans une transaction ;
  statut `RECEIVED` si tout est reçu, sinon `PARTIALLY_RECEIVED`. Solde : `PARTIALLY_RECEIVED` → `CLOSED`
  (le reliquat n'est plus attendu, ni « en retard », ni compté comme « déjà en commande »).
- Répartition des rôles (vérifiée par le serveur : `SecurityConfig` pour les routes, entité pour le montant) :
  les deux rôles gèrent produits, mouvements, réceptions, soldes, brouillons, propositions, PDF et l'assistant ;
  le **responsable seul** approuve / refuse, annule un bon validé, crée / modifie / supprime un fournisseur
  (le magasinier les consulte), gère les comptes et règle les paramètres de gestion.
- Notifications : `target_role` NULL = communes à tous (cas ci-dessous), sinon visibles du seul rôle ciblé
  (`APPROVAL_REQUESTED` → responsables ; `ORDER_APPROVED` / `ORDER_REJECTED` → magasiniers). Une notification
  dont l'action est faite (demande traitée, bon resoumis) est marquée lue dans la même transaction.
- Notifications communes à tous les utilisateurs : `THRESHOLD_REACHED` à la sortie de stock qui fait
  passer un produit d'au-dessus du seuil à « au seuil ou en dessous » (dans la transaction du mouvement) ;
  `STOCKOUT_FORECAST` pour les produits `CRITICAL` ou `OUT_OF_STOCK` ; `LATE_DELIVERY` pour les bons en
  retard. Pas de doublon tant qu'une notification non lue du même type existe pour le même produit ou bon
  (rappel possible après lecture). Vérification (`NotificationCheckService.checkNow`) : chaque jour à 7 h,
  au démarrage et à la demande. Les messages sont construits dans `NotificationMessages`.
- Tableau de bord (`DashboardService`) : simple assemblage des services existants, aucune règle nouvelle.
- Front : `ToastService` = messages éphémères en bas d'écran ; « notification » = alertes métier
  (`NotificationStore`, cloche, page `/notifications`).
- L'IA ne fait jamais de SQL libre : elle appelle des outils (`@Tool`) qui utilisent les services.
  Un bon créé par l'IA reste en `DRAFT` jusqu'à sa validation (ou son approbation au-delà du seuil) par un
  utilisateur ; l'IA ne soumet, n'approuve, ne refuse ni n'annule jamais un bon.
- Périmètre de l'assistant (bloc « PÉRIMÈTRE », en tête des consignes de `AssistantPrompts`) : uniquement l'entreprise
  dans Prévistock (stock, produits, prévisions, bons, réceptions, fournisseurs, notifications, rapport, usage de
  l'application). Hors sujet : refus par la phrase fixe `OFF_TOPIC_REFUSAL`, sans outil ; si le message décrit un danger
  immédiat, seule la phrase `EMERGENCY_SENTENCE` (« appelez le 112 ») s'ajoute, même à une demande mixte, dont seule la partie
  métier est traitée. C'est une consigne, pas un filtre infaillible.
- Mode d'emploi donné à l'assistant (bloc « UTILISATION DE PRÉVISTOCK » de `AssistantPrompts`) : pages, filtres et droits réels
  de chaque rôle. Sans lui, le modèle invente. Le **tenir à jour** quand une page, un filtre ou un droit change. Les totaux
  par statut viennent des outils (`ProductsToOrderResult`), jamais d'un comptage par le modèle.
- Serveur MCP (paquet `mcp`, `spring.ai.mcp.server` dans `application.yaml`) : protocole `STATELESS` (chaque requête
  JSON-RPC est indépendante), point d'accès `/api/mcp`, protégé par le JWT comme le reste de l'API (401 sans jeton).
  **Un seul outil, en lecture** : `getProductsToOrder` (`StockMcpTools`), publié par le seul `ToolCallbackProvider` de
  `McpServerConfig` ; le calcul est partagé avec l'assistant (`ProductsToOrderFinder`). Les outils de l'assistant
  (dont `prepareDraftOrder`) ne sont jamais exposés : `McpServerIntegrationTest` vérifie qu'un seul outil est listé.

## Choix du LLM

Le **responsable** choisit le fournisseur d'IA (Claude ou Gemini) dans la page **Paramètres** (colonne
`app_settings.ai_provider`, V10) : il sert à **toute** l'application (assistant, rapport hebdomadaire manuel et
planifié). Le magasinier ne choisit pas de modèle (pas de champ `provider` dans `POST /api/assistant/chat`) :
envoyer les données de l'entreprise à un fournisseur, et le payer, est une décision de gestion. Un fournisseur
sans clé ne peut pas être choisi ; si la clé du fournisseur choisi est retirée, l'autre prend le relais et la page
Paramètres l'affiche en avertissement (`unavailableAiChoice`). Clés dans `.env` : `ANTHROPIC_API_KEY` et/ou `GEMINI_API_KEY` (jamais en base).
Tant que le responsable n'a rien choisi (colonne NULL), ou si la clé du fournisseur choisi manque,
`AI_PROVIDER` (`anthropic` ou `google-genai`) donne le fournisseur ; si sa clé manque, l'autre fournisseur
configuré est pris. `spring.ai.model.chat` n'est
plus utilisé et `ChatClientAutoConfiguration` est désactivée : `AiConfig` construit un `ChatClient` par modèle
(classes `AiProvider`, `AiStatus`, `AiChatClients`). Aucun changement de code pour basculer.
Modèles surchargeables par `ANTHROPIC_MODEL` (défaut `claude-opus-5-5`) et `GEMINI_MODEL` (défaut `gemini-3.5-flash`).
Le `.env` est lu comme fichier de propriétés : une variable laissée vide vaut « vide », pas la valeur par défaut
(clés à `not-set`, lignes de modèle commentées, voir `.env.example`). Sans clé (valeur `not-set`), l'application fonctionne et l'IA répond « assistant non configuré » (HTTP 503) ;
les tests n'utilisent ni clé ni réseau. Seule exception, lancée à la demande : l'évaluation sur le **jeu de référence**
(golden dataset, `src/test/resources/golden/assistant-golden.json`, 31 cas notés par `GoldenChecker` sur les sources
consultées, les brouillons et des faits attendus ; rapport `target/golden-report.md`, seuil 90 %, Claude Haiku par
défaut). La relancer après tout changement de consignes ou de modèle. Ne jamais définir `temperature`, `top-p`, `top-k` ni `tool-choice`
(refusés par `claude-opus-5-5`). Conception : `docs/architecture/assistant-ia.md` et `docs/adr/`.
Coût estimé : sous chaque réponse de l'assistant, jetons de toute la question (boucle d'outils comprise) et coût en
dollars (`AiCostCalculator`, prix par modèle dans `app.ai.pricing` de `application.yaml`, à tenir à jour ; un modèle
sans prix affiche « coût inconnu »). Sortie facturée = total − entrée (la réflexion de Gemini est comptée à part).
C'est une estimation : la facture du fournisseur fait foi.
Coût total (étape 19, V14, paquet `ai.usage`) : `AiClient` enregistre **chaque** appel, échecs compris, dans `ai_usage`
(date, fonctionnalité `ASSISTANT` ou `WEEKLY_REPORT`, modèle, jetons, coût figé, issue), **jamais** l'auteur, la question
ni la réponse (minimisation des données) ; si l'enregistrement échoue, la réponse est quand même renvoyée. Le **responsable seul** consulte les totaux
(`GET /api/ai-usage/summary`, carte « Coût de l'IA » de la page Paramètres) : mois en cours, mois précédent, depuis le
début. Un coût inconnu (NULL) est compté à part, jamais comme 0. Pas de plafond.

## Git / GitHub

Dépôt privé `Alucarrdkk/MakerHub`. Branches : `main` ← `dev` ← `step-N-nom`.

1. Chaque étape : branche `step-N-nom` créée depuis `dev` à jour, commits clairs, push, **pull request vers `dev`**.
2. L'utilisateur relit et **merge lui-même**. Ne jamais merger, ni pousser directement sur `dev` ou `main`.
3. Après le merge : **demander** avant de supprimer la branche de l'étape, puis mettre `dev` à jour.

## Réalisation par étapes

Agents spécialisés lancés sur le modèle **Opus** : `spring-boot-expert`, `postgres-expert`,
`angular-expert`, `test-engineer`, `code-reviewer` (relecture en fin d'étape).
Chaque étape est vérifiée (build, tests, navigateur) avant la suivante.

| Étape | Contenu | État |
|---|---|---|
| 0 | Socle : projets, Docker, dépôt | fait |
| 1 | Authentification JWT, rôles, connexion | fait |
| 2 | Produits et fournisseurs | fait |
| 3 | Mouvements de stock | fait |
| 4 | Prévision des ruptures | fait |
| 5 | Bons de commande + PDF | fait |
| 6 | Réception des livraisons | fait |
| 7 | Notifications et tableau de bord | fait |
| 7b | Refonte visuelle du frontend (identité, thème, coquille, tableaux, dialogues) | fait |
| 8 | Assistant IA et rapport hebdomadaire (conception : `docs/architecture/assistant-ia.md`) | fait — recette faite avec Gemini (`gemini-3.5-flash-lite`), Claude non testé |
| 8b | Circuit d'approbation des bons au-delà d'un seuil et répartition des rôles (conception : `docs/architecture/approbation-des-bons.md`) | fait |
| 9 | Finitions et documentation de défense (index : `docs/README.md`) | fait |
| 10 | Paramètres de gestion réglables par le responsable (seuil d'approbation, marge, couverture, hausse inhabituelle, fournisseur d'IA) | fait |
| 11 | Nouvelle mise en page du PDF des bons de commande (couleurs de l'application, chiffres clés, TVA indicative 21 %) | fait |
| 12 | Fiche entreprise : le nom, l'adresse et la TVA du client sur les bons de commande, dans le menu et pour l'IA | fait |
| 13 | Assistant limité aux questions sur l'entreprise (refus fixe hors sujet, 112 seulement en cas de danger) | fait |
| 14 | Serveur MCP exposant un outil en lecture (produits à commander), protégé par le JWT | fait |
| 15 | Jeu de référence (golden dataset) de l'assistant et évaluation avec un vrai modèle | fait — dernière évaluation le 15/12/2026 : 27 / 27 avec Claude Haiku |
| 16 | Taux de TVA par produit (0, 6, 12 ou 21 %), figé sur les lignes de bon, récapitulatif par taux sur le PDF | fait |
| 17 | Délai de livraison par produit (le délai du fournisseur devient un délai habituel proposé à la création) | fait — évaluation golden relancée : 27 / 27 avec Claude Haiku |
| 18 | Nouveau nom affiché : Prévistock (identifiants techniques inchangés) | fait — évaluation golden relancée : 26 / 27 avec Claude Haiku (seuil 90 % atteint) |
| 19 | Coût total de l'IA conservé en base et affiché au responsable (page Paramètres) | fait |
