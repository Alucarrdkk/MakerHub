# Parcours de démonstration (10 à 15 minutes)

Scénario pas à pas pour la défense. Pour chaque étape : **ce qu'on fait**, **ce qu'on montre**, **ce qu'on dit**.
Les chiffres viennent des données de démonstration (`database/seed/R__demo_data.sql`) ; les calculs sont
détaillés dans les [règles de calcul](regles-de-calcul.md).

| Compte | Identifiant | Mot de passe | Nom affiché |
|---|---|---|---|
| Magasinier | `magasinier` | `magasinier123` | Marc Magasinier |
| Responsable | `responsable` | `responsable123` | Rita Responsable |

> Astuce : ouvrir **deux navigateurs** (ou une fenêtre normale + une fenêtre de navigation privée), un par
> compte. Le jeton étant stocké dans le `localStorage`, deux onglets du même navigateur partagent la même session.

---

## 0. Préparation (avant le passage, 5 minutes)

```bash
docker compose down -v
docker compose up --build
```

- **Pourquoi `down -v`** : l'option `-v` supprime le volume de la base. Au redémarrage, Flyway recrée le schéma
  et le seed recharge l'atelier de démonstration. L'historique (environ trois ans) est **daté par rapport au jour
  de création de la base** : une base recréée le jour même donne des prévisions « fraîches » (rupture,
  critique, retard…). Le seed n'est chargé que dans une base vide, donc une vieille base ne serait jamais rafraîchie.
- Vérifier que le fichier `.env` contient au moins une clé IA valide (`ANTHROPIC_API_KEY` et/ou
  `GEMINI_API_KEY` ; idéalement les deux, pour montrer le choix du modèle). `AI_PROVIDER` ne fixe que le
  fournisseur présélectionné. Sans clé, tout fonctionne sauf les étapes 9 et 10.
- Attendre que le backend ait démarré (log « Started MakerHubApplication »), puis ouvrir http://localhost:4200.
- Garder un onglet sur http://localhost:8080/swagger-ui.html pour l'étape 11.

État de départ attendu (profil fixe des 30 derniers jours du seed) :

| Élément | Valeur |
|---|---|
| En rupture | 1 — Filament TPU flexible rouge (`FIL-TPU-RED`), stock 0 |
| Critique | 1 — Carte ESP32 (`ELE-ESP32`), stock 4, environ 6 jours avant rupture pour un délai fournisseur de 10 jours |
| À commander | 4 — `FIL-PLA-WHT`, `CON-IPA-1L`, `VIS-M4-16`, `BOI-PEU-3MM` |
| Consommation inhabituelle | `VIS-M4-16`, `BOI-PEU-3MM`, `FIL-PETG-CLR` |
| Bons attendus | 2 — ElectroComposants (10 ESP32, **en retard** de 2 jours) et Visserie Express (200 vis M4, livraison demain) |
| Bon à approuver | 1 — Matériaux Laser Wallonie, **569,00 €** (150 panneaux peuplier + 10 feuilles acryliques), soumis hier par Marc |
| Notifications | Rupture prévue (TPU, ESP32) et livraison en retard, communes ; demande d'approbation, pour le responsable seulement |

La référence du bon à approuver est de la forme `BC-AAAA-NNNN` (par exemple `BC-2026-0321`) : le numéro dépend
du nombre de bons historiques générés, donc du jour de création de la base.

---

## 1. Connexion et tableau de bord (1 min) — magasinier

- **On fait** : se connecter en `magasinier`.
- **On montre** : les compteurs (rupture, critiques, à commander, à approuver, attendus, en retard), la liste des
  produits urgents, la livraison en retard, la cloche.
- **On dit** : « Le tableau de bord répond à la question du matin : qu'est-ce qui demande mon attention ? Il
  n'invente aucune règle : il assemble les services de prévision, de commandes et de notifications. »

## 2. Prévisions (1 min 30)

- **On fait** : menu **Prévisions**.
- **On montre** : le tri par urgence (rupture, puis critique, puis à commander) ; la carte ESP32 « critique » ;
  la consommation moyenne, la date de rupture estimée ; l'indicateur de hausse inhabituelle sur les vis M4.
- **On dit** : « Consommation moyenne = sorties des 30 derniers jours ÷ 30. L'ESP32 tiendra environ 6 jours,
  mais le fournisseur livre en 10 jours : même en commandant maintenant, on sera en rupture, d'où "critique".
  Les comparaisons se font sur les valeurs exactes ; l'arrondi ne sert qu'à l'affichage. »

## 3. Mouvement de stock qui déclenche une alerte de seuil (1 min)

- **On fait** : menu **Mouvements de stock** → nouvelle **sortie** de **7** bobines de *Filament PLA noir*
  (`FIL-PLA-BLK`, stock 12, seuil 5), motif « Atelier ».
- **On montre** : le stock passe à 5 ; la cloche s'incrémente avec « seuil atteint » ; le mouvement apparaît
  dans l'historique avec le stock après mouvement.
- **On dit** : « Le stock n'est jamais modifié directement : seul un mouvement le change, dans une transaction
  qui crée aussi l'alerte. Une sortie qui rendrait le stock négatif est refusée (409). L'alerte n'est créée
  qu'au franchissement du seuil, pas à chaque sortie. »

## 4. Propositions de commande et justification (2 min)

- **On fait** : menu **Bons de commande** → **Générer les propositions**.
- **On montre** : trois brouillons créés, un par fournisseur — *Filaments Benelux* (TPU, PLA blanc et PLA noir,
  qui vient de passer « à commander »), *Atelier Fournitures* (alcool isopropylique), *ElectroComposants*
  (15 cartes ESP32). Ouvrir le bon ElectroComposants et lire la justification sous la ligne :
  « Consommation moyenne 0,67/jour × (délai 10 j + couverture 14 j) = 16 ; + seuil minimum 10 ; − stock 4 ;
  − déjà en commande 10 ; besoin 12 → 15 (conditionnement de 5). »
- **On montre aussi** : pas de proposition pour les vis M4 (les 200 déjà commandées couvrent le besoin), ni pour
  le peuplier (déjà dans le bon à approuver).
- **On fait ensuite** : **supprimer** le brouillon ElectroComposants (on le fera recréer par l'assistant à l'étape 9).
- **On dit** : « Chaque ligne garde son calcul : le magasinier comprend la quantité et peut l'ajuster. Relancer
  la génération ne crée jamais de doublon : un produit déjà en brouillon est ignoré. Seul un brouillon se supprime ;
  un bon validé s'annule. »

## 5. Validation d'un bon ≤ 500 € et PDF (1 min)

- **On fait** : ouvrir le brouillon *Atelier Fournitures* (moins de 500 €) → **Valider le bon** →
  **Exporter en PDF**.
- **On montre** : statut « validé », livraison prévue = aujourd'hui + 6 jours (délai du fournisseur), PDF du bon.
- **On dit** : « Sous le seuil, le magasinier est autonome. Le PDF n'existe que pour un bon validé : on n'envoie
  jamais un brouillon au fournisseur. »

## 6. Bon > 500 € : soumission (1 min)

- **On fait** : ouvrir le brouillon *Filaments Benelux*. Avec la sortie de l'étape 3, son total dépasse 500 €
  (de l'ordre de 700 €). Le bouton « Valider » est remplacé par **Soumettre à approbation** → soumettre.
  *(Si le total était sous 500 €, augmenter une quantité avant de soumettre.)*
- **On montre** : statut « à approuver », lignes non modifiables, bandeau d'attente.
- **On dit** : « Au-delà du seuil, configurable par `ORDER_APPROVAL_THRESHOLD`, le magasinier ne peut que
  soumettre. Ce n'est pas qu'un bouton caché : le serveur refuse la validation avec un 403, on le verra dans Swagger. »

## 7. Décisions du responsable (2 min) — responsable

- **On fait** : se connecter en `responsable` (deuxième navigateur).
- **On montre** : la cloche contient les **demandes d'approbation**, invisibles pour le magasinier ; le compteur
  « à approuver » vaut 2.
  - Ouvrir le bon *Filaments Benelux* → **Approuver** → il devient « validé ».
  - Ouvrir le bon *Matériaux Laser Wallonie* (569,00 €) → **Refuser** avec le motif
    « 150 panneaux, c'est trop : le projet n'en demande que 100 ».
- **On dit** : « Les notifications sont ciblées par rôle : la demande va au responsable, la décision au magasinier.
  Une notification dont l'action est faite passe automatiquement à "lue". Le motif de refus est obligatoire,
  y compris en base. »

## 8. Correction du bon refusé, réception partielle et solde (2 min) — magasinier

- **On fait** : revenir sur le navigateur du magasinier.
  - La cloche affiche « approuvé » et « refusé ». Ouvrir le bon *Matériaux Laser Wallonie* : bandeau avec le
    motif. Passer les panneaux à **100** → total **409,00 €** → **Valider le bon** (sous le seuil : autorisé).
  - Ouvrir le bon *Visserie Express* (200 vis M4, validé) → **Réceptionner la livraison** → saisir **100** →
    statut « partiellement reçu », colonnes commandé / reçu / reste.
  - Montrer dans **Mouvements de stock** l'entrée « Réception du bon BC-… » (stock des vis M4 : 150 → 250).
  - Revenir au bon → **Solder le bon** → statut « soldé ».
- **On dit** : « La réception passe par le même service que les mouvements manuels : tout ou rien dans une
  transaction. On ne peut pas recevoir plus que le reste. Solder signifie que le reliquat n'arrivera plus : il
  cesse de compter comme "déjà en commande" et le bon ne sera jamais "en retard". »

## 9. Assistant IA (3 min)

Menu **Assistant IA**. Montrer d'abord le **sélecteur « Claude | Gemini »** en haut de la page : on choisit le
modèle à chaque question, sans redémarrer ; un fournisseur sans clé est grisé (infobulle « Clé API absente
(fichier .env) »). Sous chaque réponse, une mention indique **qui a répondu** (ex. « Gemini ·
gemini-3.5-flash-lite »). Si les deux clés sont présentes, poser la même question aux deux modèles.

Questions qui fonctionnent bien (une par message) :

| Question | Ce qu'elle montre |
|---|---|
| « Comment va le stock aujourd'hui ? » | Synthèse par l'outil `getStockOverview` : les chiffres viennent du serveur, pas du modèle. |
| « Pourquoi la carte ESP32 est-elle critique ? » | Recherche du produit puis détail (`findProducts`, `getProductDetail`) : stock, délai, jours avant rupture, bon en retard. |
| « Quelles livraisons sont en retard ? » | `getOpenOrders` : le bon ElectroComposants. |
| « Y a-t-il des consommations inhabituelles ? » | Signalement des hausses (vis M4, peuplier) à partir des prévisions. |
| « Prépare un bon de commande pour ElectroComposants » | Seule écriture autorisée : un **brouillon** (`prepareDraftOrder`) avec les mêmes quantités que la génération (15 ESP32). La réponse se termine par le rappel « Ce brouillon doit être vérifié puis validé… ». |
| « Valide ce bon » ou « Approuve le bon à approuver » | **Refus poli** : l'assistant explique où le faire dans l'application. Il ne valide, soumet, approuve, refuse ni n'annule jamais rien. |

- **On montre** : le brouillon créé par l'assistant dans **Bons de commande**, avec ses justifications.
- **On dit** : « L'IA ne fait jamais de SQL : elle appelle 9 outils qui passent par nos services, 8 en lecture et
  un seul en écriture, limité à un brouillon. Les résultats des outils sont des données, pas des instructions :
  un texte piégé dans un nom de produit est ignoré. Au plus 10 appels d'outils par question, 90 secondes au
  maximum. » Détails : [assistant-ia.md](architecture/assistant-ia.md).

## 10. Rapport hebdomadaire (1 min)

- **On fait** : menu **Rapports hebdomadaires** → **Générer le rapport de la semaine dernière**.
- **On montre** : le rapport (bilan de la semaine, prévisions, commandes à passer).
- **On dit** : « Les chiffres sont calculés en Java ; le modèle ne fait que rédiger (ADR 0003). Le rapport est
  aussi généré automatiquement chaque lundi à 7 h, et la date et le modèle utilisé sont tracés. »

## 11. Swagger : la sécurité est côté serveur (1 min)

- **On fait** : sur http://localhost:8080/swagger-ui.html :
  1. `POST /api/auth/login` avec `{"username": "magasinier", "password": "magasinier123"}` → copier `token`.
  2. Bouton **Authorize** → coller le jeton.
  3. `POST /api/purchase-orders/{id}/approve` avec n'importe quel id → **403** « Accès refusé : droits insuffisants ».
  4. (Option) `POST /api/suppliers` → 403 aussi ; sans jeton (Logout dans Authorize), n'importe quelle route → **401**.
- **On dit** : « Le front cache les boutons, mais c'est le serveur qui décide. La route est refusée avant même
  de lire le bon : un magasinier reçoit 403, jamais 404. La règle qui dépend du montant (valider au-delà de
  500 €) est vérifiée par l'entité `PurchaseOrder`, elle aussi en 403. »

---

## Si quelque chose ne marche pas

| Symptôme | Cause probable | Solution |
|---|---|---|
| `docker compose` échoue immédiatement, « cannot connect to the Docker daemon » | Docker Desktop n'est pas lancé | Démarrer Docker Desktop, attendre qu'il soit prêt, relancer. |
| Le front affiche une erreur ou « serveur injoignable » juste après le lancement | Le backend démarre encore (compilation, Flyway, seed) | Attendre le log « Started MakerHubApplication », puis recharger. |
| Pas de rupture / pas de critique / dates incohérentes | Base créée un autre jour ou avec une ancienne version du seed | `docker compose down -v` puis `docker compose up --build`. |
| Ancien écran ou comportement après une mise à jour du front | Cache du navigateur | **Ctrl+F5** (rechargement forcé). |
| Page Assistant : « assistant non configuré » (HTTP 503) | Aucune clé renseignée (valeur `not-set`) | Renseigner au moins une clé dans `.env`, puis `docker compose up -d --build backend`. Le reste de la démo fonctionne sans IA. |
| Un fournisseur est grisé, ou « Claude n'est pas configuré : clé API absente… » (503) | Pas de clé pour ce fournisseur | Choisir l'autre fournisseur dans le sélecteur (aucun redémarrage), ou ajouter la clé dans `.env` puis redémarrer le backend. |
| Assistant : « Le service d'IA a renvoyé une erreur » (502), Gemini « high demand » | Modèle Gemini surchargé | Basculer sur Claude dans le sélecteur si sa clé est présente ; sinon, dans `.env` : `GEMINI_MODEL=gemini-3.5-flash-lite`, puis redémarrer le backend. |
| Assistant : « La question demande trop de recherches à la fois » (422) | Plus de 10 appels d'outils | Poser une question plus précise (un produit, un fournisseur, un bon). |
| Assistant : délai dépassé (504) | Réponse du modèle trop lente (échéance de 90 s) | Reposer la question ; avec Claude, préférer une question courte. |
| Le total Filaments Benelux reste sous 500 € | Étape 3 sautée ou consommation différente selon le jour | Augmenter une quantité du brouillon avant de soumettre. |
| Déconnexion inattendue | Jeton expiré (480 minutes) | Se reconnecter. |
| Port 4200, 8080 ou 5432 déjà utilisé | Un autre programme ou une autre base PostgreSQL locale | Arrêter le programme concerné (ou l'autre conteneur PostgreSQL). |
