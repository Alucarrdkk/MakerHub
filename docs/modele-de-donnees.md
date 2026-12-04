# Modèle de données

Le schéma est créé **uniquement** par les migrations Flyway de `database/migrations/` (`V1` à `V8`),
exécutées au démarrage du backend. Hibernate ne fait que vérifier (`ddl-auto: validate`). Les données de
démonstration viennent de `database/seed/R__demo_data.sql` (voir [database/README.md](../database/README.md)).

Principe suivi partout : **les règles importantes sont aussi écrites en base** (`CHECK`, `UNIQUE`, clés
étrangères). Même une requête SQL faite à la main ne peut pas enregistrer un statut inconnu ou un stock négatif.

---

## 1. Diagramme des tables

```mermaid
erDiagram
    users ||--o{ stock_movements : "created_by"
    users ||--o{ purchase_orders : "created_by / submitted_by / validated_by / rejected_by"
    users ||--o{ weekly_reports : "generated_by"
    suppliers ||--o{ products : "fournit"
    suppliers ||--o{ purchase_orders : "destinataire"
    products ||--o{ stock_movements : "historique"
    products ||--o{ purchase_order_lines : "commandé dans"
    purchase_orders ||--|{ purchase_order_lines : "contient"
    products ||--o{ notifications : "concerne (seuil, rupture)"
    purchase_orders ||--o{ notifications : "concerne (retard, approbation)"

    users {
        bigint id PK
        varchar username UK
        varchar password_hash "BCrypt"
        varchar full_name
        varchar role "MAGASINIER | RESPONSABLE"
        timestamptz created_at
    }
    suppliers {
        bigint id PK
        varchar name UK "unique sans casse"
        varchar email
        varchar phone
        int lead_time_days "0 à 365"
    }
    products {
        bigint id PK
        varchar sku UK "unique sans casse"
        varchar name
        varchar unit
        int current_stock ">= 0"
        int min_threshold ">= 0"
        int pack_size ">= 1"
        numeric unit_price "10,2"
        bigint supplier_id FK
    }
    stock_movements {
        bigint id PK
        bigint product_id FK
        varchar type "IN | OUT"
        int quantity "> 0"
        int stock_after ">= 0"
        varchar reason
        bigint created_by FK
        timestamptz created_at
    }
    purchase_orders {
        bigint id PK
        varchar reference UK "BC-AAAA-NNNN"
        bigint supplier_id FK
        varchar status
        timestamptz created_at
        bigint created_by FK
        timestamptz submitted_at
        bigint submitted_by FK
        timestamptz validated_at
        bigint validated_by FK
        date expected_delivery_date
        timestamptz rejected_at
        bigint rejected_by FK
        varchar rejection_reason
    }
    purchase_order_lines {
        bigint id PK
        bigint purchase_order_id FK
        bigint product_id FK
        int quantity_ordered "> 0"
        int quantity_received "0 à quantity_ordered"
        numeric unit_price "prix figé"
        varchar justification
    }
    notifications {
        bigint id PK
        varchar type
        varchar message
        bigint product_id FK
        bigint purchase_order_id FK
        varchar target_role "NULL = tous"
        boolean is_read
        timestamptz created_at
    }
    weekly_reports {
        bigint id PK
        date week_start UK "un lundi"
        text content "Markdown"
        varchar generation_mode "SCHEDULED | MANUAL"
        bigint generated_by FK
        timestamptz generated_at
        varchar ai_provider
        varchar ai_model
    }
```

Toutes les clés primaires sont des `BIGINT GENERATED ALWAYS AS IDENTITY`.

---

## 2. Rôle de chaque table

| Table (migration) | Rôle | Colonnes et contraintes à retenir |
|---|---|---|
| `users` (V1) | Comptes de l'application. | Mot de passe **haché en BCrypt** (jamais en clair) ; `role` limité par `CHECK` aux deux rôles. Extension `pgcrypto` pour hacher les mots de passe du seed au même format que Spring. |
| `suppliers` (V2) | Fournisseurs. | `lead_time_days` (délai de livraison) alimente prévisions et quantités. Nom unique **sans tenir compte de la casse** (index `uq_suppliers_name` sur `lower(name)`). |
| `products` (V2) | Catalogue. | `current_stock` **jamais négatif** et modifié seulement par les mouvements ; `min_threshold` (seuil) ; `pack_size` (conditionnement : on commande des colis entiers) ; `unit_price` en `NUMERIC(10,2)` (pas d'erreur d'arrondi). Un produit a **un seul fournisseur**. SKU unique sans casse. |
| `stock_movements` (V3) | Historique complet qui explique le stock. | `quantity > 0`, le sens vient de `type` ; `stock_after` (stock juste après) pour relire l'évolution sans recalcul. Pas de `ON DELETE CASCADE` côté produit : un produit qui a un historique ne peut pas être supprimé. Index `(product_id, created_at DESC)` pour les sommes de sorties sur 30 / 7 jours. |
| `purchase_orders` (V4, V5, V8) | Bons de commande. | `reference` unique tirée de la séquence `purchase_order_reference_seq` (pas de « max + 1 » : deux créations simultanées ont deux numéros différents). `status` limité par `CHECK`. Colonnes du circuit d'approbation ajoutées en V8. |
| `purchase_order_lines` (V4) | Lignes d'un bon. | **Prix figé** à l'ajout (un changement de prix catalogue ne modifie pas un bon existant) ; `quantity_received ≤ quantity_ordered` ; un produit au plus une fois par bon (`UNIQUE (purchase_order_id, product_id)`) ; `justification` = calcul d'une ligne proposée automatiquement (NULL si saisie à la main). Supprimer un brouillon supprime ses lignes (`ON DELETE CASCADE`). |
| `notifications` (V6, V8) | Alertes affichées dans la cloche et la page Notifications. | Lien vers un produit **ou** un bon (`ON DELETE CASCADE` : l'alerte disparaît avec son objet). `target_role` (V8) : NULL = visible par tous, sinon par ce seul rôle. |
| `weekly_reports` (V7) | Rapports hebdomadaires rédigés par l'IA. | Une ligne par semaine (`week_start` unique, `CHECK` : un lundi) ; contenu de 1 à 20 000 caractères ; fournisseur et modèle d'IA tracés. |

### Contraintes importantes de `purchase_orders`

| Contrainte | Garantit |
|---|---|
| `ck_purchase_orders_status` | Statut parmi `DRAFT`, `PENDING_APPROVAL`, `VALIDATED`, `PARTIALLY_RECEIVED`, `RECEIVED`, `CANCELLED`, `CLOSED`. |
| `ck_purchase_orders_validation_dates` | Hors `DRAFT` et `PENDING_APPROVAL`, un bon a forcément une date de validation et une date de livraison prévue. |
| `ck_purchase_orders_submission` | Un bon `PENDING_APPROVAL` a une date de soumission. |
| `ck_purchase_orders_rejection` / `_rejection_reason` | Un refus a toujours une date **et** un motif non vide. |

Les auteurs (`created_by`, `submitted_by`, `validated_by`, `rejected_by`, ainsi que `stock_movements.created_by`
et `weekly_reports.generated_by`) sont en `ON DELETE SET NULL` : supprimer un compte ne fait jamais disparaître
l'historique.

**Pas de table « réception »** : une réception, ce sont ses mouvements `IN` (motif « Réception du bon BC-… »,
auteur, date) et la mise à jour de `quantity_received`. **Pas de table « prévision »** : les prévisions sont
recalculées à chaque demande. **Le seuil d'approbation n'est pas en base** : il vit dans la configuration
(`app.orders.approval-threshold`), le total d'un bon se recalcule à partir de ses lignes.

---

## 3. Cycle de vie d'un bon de commande

Les transitions sont contrôlées par l'entité `PurchaseOrder` (une méthode par transition) ; les routes
réservées par `SecurityConfig`. Détails du circuit d'approbation : [approbation-des-bons.md](architecture/approbation-des-bons.md).

```mermaid
stateDiagram-v2
    [*] --> DRAFT : création manuelle,<br/>propositions automatiques,<br/>assistant IA (magasinier ou responsable)

    DRAFT --> VALIDATED : valider<br/>total ≤ seuil, les deux rôles<br/>total > seuil, responsable seul
    DRAFT --> PENDING_APPROVAL : soumettre (total > seuil)<br/>magasinier
    DRAFT --> [*] : supprimer (les deux rôles)

    PENDING_APPROVAL --> VALIDATED : approuver<br/>responsable
    PENDING_APPROVAL --> DRAFT : refuser avec motif (responsable)<br/>ou retirer la demande (magasinier)

    VALIDATED --> PARTIALLY_RECEIVED : réception partielle<br/>(les deux rôles)
    VALIDATED --> RECEIVED : réception complète
    VALIDATED --> CANCELLED : annuler, rien reçu<br/>responsable
    PARTIALLY_RECEIVED --> PARTIALLY_RECEIVED : nouvelle réception partielle
    PARTIALLY_RECEIVED --> RECEIVED : le reste arrive
    PARTIALLY_RECEIVED --> CLOSED : solder (le reste ne viendra pas)<br/>les deux rôles

    RECEIVED --> [*]
    CLOSED --> [*]
    CANCELLED --> [*]
```

| Statut | Libellé | Modifiable | Compte comme « déjà en commande » | Peut être en retard | PDF |
|---|---|:-:|:-:|:-:|:-:|
| `DRAFT` | brouillon | oui | non | non | non |
| `PENDING_APPROVAL` | à approuver | non | non | non | non |
| `VALIDATED` | validé | non | oui | oui | oui |
| `PARTIALLY_RECEIVED` | partiellement reçu | non | oui (le reste) | oui | oui |
| `RECEIVED` | reçu | non | non | non | oui |
| `CLOSED` | soldé | non | non | non | oui |
| `CANCELLED` | annulé | non | non | non | non |

Règles complémentaires :

- **Valider / approuver** fixe `validated_at`, `validated_by` et `expected_delivery_date = aujourd'hui + délai du fournisseur`.
- Un bon vide, ou dont un produit n'est plus fourni par ce fournisseur, ne peut être ni validé, ni soumis, ni approuvé (409).
- Un fournisseur ne peut avoir qu'**un seul bon en préparation** créé à la main (brouillon ou à approuver) :
  on ne découpe pas une grosse commande en petits bons pour échapper à l'approbation.
- La **réception** est refusée au-delà du reste à recevoir (un surplus se saisit par un mouvement manuel).

---

## 4. Types de notifications et destinataires

| Type | Déclenché par | Visible par (`target_role`) | Concerne |
|---|---|---|---|
| `THRESHOLD_REACHED` | Une **sortie** fait passer le stock d'au-dessus du seuil à « au seuil ou en dessous » (dans la transaction du mouvement) | tous (NULL) | produit |
| `STOCKOUT_FORECAST` | Vérification : produit `CRITICAL` ou `OUT_OF_STOCK` | tous (NULL) | produit |
| `LATE_DELIVERY` | Vérification : bon validé ou partiellement reçu dont la livraison prévue est dépassée | tous (NULL) | bon |
| `APPROVAL_REQUESTED` | Soumission d'un bon à approbation | `RESPONSABLE` | bon |
| `ORDER_APPROVED` | Approbation d'un bon soumis | `MAGASINIER` | bon |
| `ORDER_REJECTED` | Refus d'un bon soumis (motif dans le bon) | `MAGASINIER` | bon |

- **Vérification** (`NotificationCheckService.checkNow`) : chaque jour à 7 h, au démarrage du backend, et à la
  demande (bouton « Vérifier maintenant », `POST /api/notifications/check`).
- **Anti-doublon** : pas de nouvelle notification tant qu'il en existe une **non lue** du même type pour le même
  produit ou bon. Une fois lue, la vérification suivante peut en recréer une (rappel).
- **Marquage automatique** : quand l'action est faite, la notification correspondante passe à « lue » dans la
  même transaction (ex. une demande d'approbation traitée, ou retirée ; un refus suivi d'une nouvelle soumission).
- Les textes sont construits dans `NotificationMessages`.
