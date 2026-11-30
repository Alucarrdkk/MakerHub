# Étape 8b — Circuit d'approbation des bons de commande et répartition des rôles : conception

> Document de conception écrit **avant** l'implémentation. Le backend et le frontend sont développés en
> parallèle sur le contrat du §6, qui est **figé** : aucun champ ni message ne se renomme sans prévenir l'autre
> équipe. Décision courte associée : `docs/adr/0005-approbation-au-dela-d-un-seuil.md`.

## 0. En une page

- **Objectif** : un circuit réaliste pour un petit atelier. Le magasinier reste **autonome au quotidien** ;
  le responsable n'intervient que lorsqu'un **montant important** ou un **fournisseur** est en jeu.
- **Seuil d'approbation** : 500,00 € par défaut, réglable par `app.orders.approval-threshold`
  (variable `ORDER_APPROVAL_THRESHOLD`). Écrit à un seul endroit : la configuration.
- **Un statut en plus** : `PENDING_APPROVAL` (« à approuver »), entre `DRAFT` et `VALIDATED`.
  - Montant ≤ seuil : le magasinier **valide** lui-même, comme aujourd'hui.
  - Montant > seuil : le magasinier **soumet** ; un responsable **approuve** (→ validé) ou **refuse** avec un
    motif obligatoire (→ retour en brouillon, motif conservé et affiché). Le magasinier peut **retirer** sa
    demande avant la décision.
  - Un responsable **valide directement** un bon au-delà du seuil : pour lui, valider = approuver.
- **Rôles** : annuler un bon validé et gérer les fournisseurs deviennent réservés au responsable ; le reste
  est inchangé. Les droits sont **vérifiés par le serveur** (`SecurityConfig` pour les routes réservées,
  entité `PurchaseOrder` pour la règle qui dépend du montant).
- **Notifications ciblées par rôle** (colonne `target_role`) : la demande d'approbation va aux responsables,
  la décision aux magasiniers. Les alertes existantes restent communes à tous.
- **Tableau de bord** : compteur « Bons à approuver ». **Assistant IA** : lit les bons à approuver ; il ne
  soumet, n'approuve, ne refuse ni n'annule jamais rien.
- **Une migration** `V8__add_purchase_order_approval.sql` ; un bon de démo « À approuver » ajouté au seed
  (base vide uniquement).

---

## 1. Point de départ et écarts

Ce qui existe (étapes 5 à 8) et sur quoi on s'appuie :

| Élément existant | Ce qui change |
|---|---|
| `PurchaseOrder` protège ses règles de statut (aucun setter, `BusinessRuleException` → 409) | 4 nouvelles méthodes (`submitForApproval`, `approve`, `reject`, `withdrawSubmission`) ; `validate` reçoit le validateur et le seuil. Les règles restent **dans l'entité**. |
| `PurchaseOrderService.getOrderForUpdate` (verrou `SELECT … FOR UPDATE`) | Utilisé par **toutes** les nouvelles écritures. |
| `PurchaseOrderService.validate(id)` | Déplacé dans un nouveau `PurchaseOrderApprovalService` avec les autres étapes du circuit (même découpage que `ReceptionService` pour la réception et le solde). |
| `SecurityConfig` : seule règle de rôle = `/api/users/**` | 6 règles de route en plus (§7). Même endroit, même style. |
| Notifications communes à tous (pas de `user_id`) | Colonne facultative `target_role` : `NULL` = tous (cas existants inchangés). |
| Anti-doublon : pas de nouvelle notification tant qu'une non lue du même type existe pour le même bon | Conservé tel quel. Ajout : une notification dont l'action est faite est marquée lue automatiquement (§8.3). |
| Propositions : un produit déjà dans un **brouillon** est ignoré | Étendu aux bons **à approuver** (sinon la génération proposerait deux fois le même produit). |
| `PurchaseOrderMapper.toDetail(order, today)` appelé aussi par `ReceptionService` | Le détail a besoin du seuil : `ReceptionService` passe par `purchaseOrderService.toDetail(order)` (méthode rendue publique). |

Écart signalé, non traité ici : le rapport hebdomadaire ne mentionne pas les bons à approuver (§14).

---

## 2. Statuts et transitions

### 2.1 Diagramme

```mermaid
stateDiagram-v2
    [*] --> DRAFT : créer / générer les propositions\n(M, R, IA)
    DRAFT --> VALIDATED : valider\nM si total ≤ seuil · R quel que soit le total
    DRAFT --> PENDING_APPROVAL : soumettre\n(M, R) si total > seuil
    PENDING_APPROVAL --> VALIDATED : approuver (R)
    PENDING_APPROVAL --> DRAFT : refuser avec motif (R)
    PENDING_APPROVAL --> DRAFT : retirer la demande (M, R)
    DRAFT --> [*] : supprimer (M, R)
    VALIDATED --> PARTIALLY_RECEIVED : réceptionner en partie (M, R)
    VALIDATED --> RECEIVED : réceptionner tout (M, R)
    PARTIALLY_RECEIVED --> RECEIVED : réceptionner le reste (M, R)
    PARTIALLY_RECEIVED --> CLOSED : solder (M, R)
    VALIDATED --> CANCELLED : annuler (R)
```

M = `MAGASINIER`, R = `RESPONSABLE`, IA = assistant (brouillon uniquement).

### 2.2 Règles exactes

| Action | Statut requis | Autres conditions (vérifiées dans cet ordre) | Effet |
|---|---|---|---|
| **Valider** | `DRAFT` | au moins une ligne ; chaque produit encore fourni par le fournisseur du bon ; si total > seuil, l'utilisateur doit être `RESPONSABLE` (sinon **403**) | `VALIDATED`, `validated_at` = maintenant, `validated_by` = utilisateur, livraison prévue = aujourd'hui + délai fournisseur |
| **Soumettre** | `DRAFT` | au moins une ligne ; produits encore fournis ; total **> seuil** (sinon 409 : « validez-le directement ») | `PENDING_APPROVAL`, `submitted_at`, `submitted_by` ; notification `APPROVAL_REQUESTED` |
| **Approuver** | `PENDING_APPROVAL` | rôle `RESPONSABLE` (route) ; au moins une ligne ; produits encore fournis (un produit a pu changer de fournisseur pendant l'attente) | comme « valider » ; notification `ORDER_APPROVED` |
| **Refuser** | `PENDING_APPROVAL` | rôle `RESPONSABLE` (route) ; motif non vide, 500 caractères au plus | `DRAFT`, `rejected_at`, `rejected_by`, `rejection_reason` ; notification `ORDER_REJECTED` |
| **Retirer** | `PENDING_APPROVAL` | — | `DRAFT` (aucune notification) |
| Modifier les lignes, supprimer | `DRAFT` (inchangé) | — | Un bon à approuver n'est **pas** modifiable : il faut le retirer d'abord. |
| **Annuler** | `VALIDATED` (inchangé) | rôle `RESPONSABLE` (route) | `CANCELLED` |
| Réceptionner, solder, PDF | inchangés | — | — |

Précisions :

- **« Au-delà du seuil » = strictement supérieur.** Un bon de 500,00 € pile se valide directement.
- **Montant pris en compte** : celui du bon au moment de la soumission ou de la validation. Les prix sont
  figés sur les lignes (V4) et un bon à approuver n'est plus modifiable : le montant approuvé est donc
  exactement le montant soumis, **sans colonne de copie**. Un brouillon refusé puis modifié repasse par la
  règle : s'il est descendu sous le seuil, le magasinier le valide lui-même ; sinon il le soumet de nouveau.
- **Seuil modifié pendant l'attente** : sans effet sur un bon déjà soumis (l'approbation ne relit pas le seuil) ;
  le magasinier peut retirer sa demande et valider lui-même si le nouveau seuil le permet.
- **Historique conservé** : un refus ou un retrait ne vide pas `submitted_*` ; une nouvelle soumission les
  remplace. Le dernier refus (`rejected_*`) reste en base même après une approbation ultérieure (trace).
- **Propositions automatiques et assistant IA** : un produit présent dans un bon `DRAFT` **ou**
  `PENDING_APPROVAL` est ignoré ; seul un `DRAFT` est complété. Si le fournisseur n'a qu'un bon à approuver,
  un nouveau brouillon est créé pour ses **autres** produits.
- Un bon à approuver n'est **ni** « déjà en commande », **ni** en retard, **ni** exportable en PDF : il n'a pas
  été envoyé au fournisseur (`AWAITING_DELIVERY` et `EXPORTABLE` inchangés).

### 2.3 Décisions tranchées

1. **Le responsable valide directement un bon au-delà du seuil** (sans passer par « à approuver »).
   La séparation des tâches porte sur le **magasinier** : c'est lui qui ne doit pas engager seul une grosse
   dépense. Imposer au responsable de se soumettre un bon à lui-même serait une cérémonie sans contrôle réel.
   La validation enregistre `validated_by` : on sait toujours qui a engagé la dépense.
   Limite assumée : il n'y a pas de « quatre yeux » pour le responsable (petite structure, ADR 0005).
2. **Le magasinier peut retirer sa demande** avant la décision (`PENDING_APPROVAL` → `DRAFT`). Un bon à
   approuver n'étant plus modifiable, c'est le seul moyen de corriger une erreur repérée après la soumission
   sans demander au responsable de refuser. Aucun risque : le bon redevient un simple brouillon.
3. **Soumettre un bon sous le seuil est refusé (409)** : l'état « à approuver » ne contient ainsi que des bons
   qui en ont réellement besoin, et le compteur du tableau de bord reste fiable.
4. **Soumettre et retirer sont ouverts aux deux rôles côté serveur.** Aucun contournement possible : soumettre
   ne valide rien, retirer ne fait que revenir au brouillon. L'écran ne propose ces boutons qu'au magasinier ;
   le responsable, lui, approuve ou refuse.
5. **Pas de colonne `approved_by`** : approuver = valider par un responsable. `validated_by` + `validated_at`
   (existant) suffisent. L'écran affiche toujours « Validé le … par … » : déduire « approuvé » de `submittedAt`
   serait faux pour un bon refusé, corrigé sous le seuil puis validé directement par le magasinier.
6. **Refus de rôle lié au montant = 403**, pas 409 : la même requête réussit pour un responsable, c'est donc
   une question de droits, avec un message français précis (nouvelle `ForbiddenActionException`).

---

## 3. Modèle de données

### 3.1 Diagramme (tables concernées)

```mermaid
erDiagram
    USERS ||--o{ PURCHASE_ORDERS : "crée (created_by)"
    USERS ||--o{ PURCHASE_ORDERS : "soumet (submitted_by)"
    USERS ||--o{ PURCHASE_ORDERS : "valide ou approuve (validated_by)"
    USERS ||--o{ PURCHASE_ORDERS : "refuse (rejected_by)"
    SUPPLIERS ||--o{ PURCHASE_ORDERS : "reçoit"
    PURCHASE_ORDERS ||--|{ PURCHASE_ORDER_LINES : "contient"
    PURCHASE_ORDERS ||--o{ NOTIFICATIONS : "concerne"

    PURCHASE_ORDERS {
        bigint id PK
        varchar reference UK
        varchar status "DRAFT, PENDING_APPROVAL, VALIDATED, ..."
        timestamptz created_at
        bigint created_by FK
        timestamptz submitted_at "nouveau"
        bigint submitted_by FK "nouveau"
        timestamptz validated_at
        bigint validated_by FK "nouveau"
        date expected_delivery_date
        timestamptz rejected_at "nouveau"
        bigint rejected_by FK "nouveau"
        varchar rejection_reason "nouveau, 500"
    }
    NOTIFICATIONS {
        bigint id PK
        varchar type "+ APPROVAL_REQUESTED, ORDER_APPROVED, ORDER_REJECTED"
        varchar target_role "nouveau, NULL = tous"
        bigint purchase_order_id FK
        boolean is_read
    }
```

Six colonnes sur `purchase_orders`, une sur `notifications`. Pourquoi chacune (le minimum défendable) :

| Colonne | Sert à |
|---|---|
| `submitted_at`, `submitted_by` | « Soumis par Marc le 29/11 » pour le responsable ; contrainte « un bon à approuver a été soumis ». |
| `validated_by` | Qui a engagé la dépense (validation directe ou approbation). Inconnu (`NULL`) pour les bons validés avant l'étape 8b. |
| `rejected_at`, `rejected_by`, `rejection_reason` | Bandeau « Refusé par Rita le 29/11 : … » sur le brouillon renvoyé au magasinier. |
| `notifications.target_role` | Envoyer la demande aux seuls responsables et la décision aux seuls magasiniers (§8.1). |

### 3.2 Migration `V8__add_purchase_order_approval.sql` (spécification pour postgres-expert)

Même style que V4 à V7 : contraintes nommées (`ck_`, `fk_`), commentaires en français expliquant le pourquoi.
Une contrainte CHECK ne se modifie pas : on la supprime et on la recrée sous le même nom (comme V5).

```sql
-- 1. Nouveau statut
ALTER TABLE purchase_orders DROP CONSTRAINT ck_purchase_orders_status;
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_status
    CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'VALIDATED', 'PARTIALLY_RECEIVED',
                      'RECEIVED', 'CANCELLED', 'CLOSED'));

-- 2. Un bon à approuver n'est pas encore validé : pas de dates de validation ni de livraison
ALTER TABLE purchase_orders DROP CONSTRAINT ck_purchase_orders_validation_dates;
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_validation_dates
    CHECK (status IN ('DRAFT', 'PENDING_APPROVAL')
           OR (validated_at IS NOT NULL AND expected_delivery_date IS NOT NULL));

-- 3. Colonnes du circuit. Auteurs facultatifs : ON DELETE SET NULL garde le bon si le compte est supprimé
ALTER TABLE purchase_orders
    ADD COLUMN submitted_at     TIMESTAMPTZ,
    ADD COLUMN submitted_by     BIGINT CONSTRAINT fk_purchase_orders_submitted_by REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN validated_by     BIGINT CONSTRAINT fk_purchase_orders_validated_by REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN rejected_at      TIMESTAMPTZ,
    ADD COLUMN rejected_by      BIGINT CONSTRAINT fk_purchase_orders_rejected_by  REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN rejection_reason VARCHAR(500);

-- 4. Cohérence
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_submission
    CHECK (status <> 'PENDING_APPROVAL' OR submitted_at IS NOT NULL);
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_rejection
    CHECK ((rejected_at IS NULL) = (rejection_reason IS NULL));
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_rejection_reason
    CHECK (rejection_reason IS NULL OR btrim(rejection_reason) <> '');

-- 5. Notifications : trois types et un destinataire facultatif (NULL = tous les utilisateurs)
ALTER TABLE notifications DROP CONSTRAINT ck_notifications_type;
ALTER TABLE notifications ADD CONSTRAINT ck_notifications_type
    CHECK (type IN ('THRESHOLD_REACHED', 'STOCKOUT_FORECAST', 'LATE_DELIVERY',
                    'APPROVAL_REQUESTED', 'ORDER_APPROVED', 'ORDER_REJECTED'));
ALTER TABLE notifications ADD COLUMN target_role VARCHAR(20)
    CONSTRAINT ck_notifications_target_role CHECK (target_role IN ('MAGASINIER', 'RESPONSABLE'));
```

- **Pas de nouvel index** : `idx_purchase_orders_status` (V4) sert déjà au compteur et au filtre
  `PENDING_APPROVAL` ; `idx_notifications_purchase_order_id` (V6) sert à l'anti-doublon et au marquage
  automatique. Pas d'index sur les nouvelles clés vers `users` (comme `created_by` : suppression de compte rare).
- `submitted_by`, `validated_by`, `rejected_by` ne sont pas `NOT NULL` (`ON DELETE SET NULL`), d'où la contrainte
  sur `submitted_at` seulement.
- Données existantes : aucune mise à jour (les bons historiques gardent `validated_by = NULL`).

---

## 4. Backend

### 4.1 Classes touchées (paquet `be.makerhub.order` sauf mention)

| Classe | Changement |
|---|---|
| `PurchaseOrderStatus` | `PENDING_APPROVAL("à approuver")` entre `DRAFT` et `VALIDATED` ; nouvel ensemble `IN_PREPARATION = Set.of(DRAFT, PENDING_APPROVAL)` (« produits déjà prévus » pour les propositions). Javadoc des transitions mise à jour. |
| `PurchaseOrder` | Champs `submittedAt`, `submittedBy`, `validatedBy`, `rejectedAt`, `rejectedBy`, `rejectionReason` (+ getters, toujours sans setter) ; méthodes du §4.2 ; `requiresApproval(BigDecimal threshold)` = `getTotalAmount().compareTo(threshold) > 0`. |
| `PurchaseOrderApprovalService` (**nouveau**) | `validate`, `submit`, `approve`, `reject`, `withdraw`, chacun `@Transactional`, signature `(Long orderId, String username)` (+ `String reason` pour `reject`), retour `PurchaseOrderDetail`. Dépend de `PurchaseOrderService`, `UserService`, `NotificationService`, `Clock`. |
| `PurchaseOrderService` | Perd `validate`. Reçoit le seuil (`@Value("${app.orders.approval-threshold}") BigDecimal`), le contrôle au démarrage (≥ 0, sinon `IllegalStateException` au message clair) et l'expose : `approvalThreshold()`. `toDetail(PurchaseOrder)` devient public. Ajouts : `countPendingApproval()`, `findPendingApproval(int limit)` (pour l'assistant, via `search(PENDING_APPROVAL, null, 0, limit)`). |
| `PurchaseOrderMapper` | `toSummary` : + `submittedAt`. `toDetail(order, today, approvalThreshold)` : + champs du §6.3. |
| `PurchaseOrderRepository` | `findDetailById` : `@EntityGraph` + `submittedBy`, `validatedBy`, `rejectedBy`. `findDraftsNewestFirst()` remplacée par `findByStatusesNewestFirst(Collection<PurchaseOrderStatus>)` (fournisseur + lignes). |
| `OrderProposalService` | Lit les bons `IN_PREPARATION` : brouillon à compléter = le plus récent **`DRAFT`** du fournisseur ; produits ignorés = ceux de **tous** les bons lus. Idem pour `previewProposals` (`alreadyInDraft` = « déjà dans un brouillon ou un bon à approuver », nom du champ inchangé). |
| `ReceptionService` | `purchaseOrderService.toDetail(order)` au lieu du mapper direct. |
| `PurchaseOrderController` | Routes `submit`, `approve`, `reject`, `withdraw` ; `validate` passe l'utilisateur connecté ; description `@Tag` et `@Operation` à jour. |
| `dto/RejectPurchaseOrderRequest` (**nouveau**) | `record(@NotBlank(message = "Le motif du refus est obligatoire") @Size(max = 500, message = "Le motif ne peut pas dépasser 500 caractères") String reason)`. |
| `common/ForbiddenActionException` (**nouveau**) + `GlobalExceptionHandler` | Action interdite à ce rôle **dans ce cas précis** → 403 avec le message de l'exception. |
| `security/SecurityConfig` | Règles de route du §7. |
| `security/SecurityRoles` (**nouveau**, utilitaire statique) | `Role roleOf(UserDetails)` : lit l'autorité `ROLE_…` déjà chargée par le filtre JWT (aucune requête). Utilisé par les contrôleurs Notifications et Tableau de bord. |
| `notification/*` | §8. |
| `dashboard/*` | `getDashboard(Role role)` ; compteur `pendingApprovalOrders` (§6.5). |
| `ai/*` | §10. |
| `supplier/SupplierController` | Javadoc (« lecture pour tous, écriture réservée au responsable, voir SecurityConfig »). Aucun code. |

### 4.2 Méthodes de l'entité `PurchaseOrder`

```java
// Le validateur et le seuil sont fournis par le service (l'entité ne lit pas la configuration)
public void validate(User validator, Instant at, LocalDate expectedDeliveryDate, BigDecimal approvalThreshold)
public void submitForApproval(User submitter, Instant at, BigDecimal approvalThreshold)
public void approve(User approver, Instant at, LocalDate expectedDeliveryDate)
public void reject(User approver, Instant at, String reason)   // reason déjà nettoyé (strip) par le service
public void withdrawSubmission()
public boolean requiresApproval(BigDecimal approvalThreshold)
```

- Ordre des contrôles de `validate` : statut (409) → lignes (409) → fournisseur des produits (409) →
  rôle et montant (403). Ainsi un bon déjà validé renvoie toujours 409, quel que soit le rôle.
- `validate` et `approve` partagent une méthode privée `markValidated(User, Instant, LocalDate)` et le contrôle
  privé `requireReadyToSend(String action)` (lignes + fournisseur), aussi utilisé par `submitForApproval`.
- Instants tronqués à la microseconde, comme `createdAt` et `validatedAt` aujourd'hui.
- `reject` : motif vide → `InvalidRequestException` (400) par sécurité, même si le DTO l'a déjà refusé.
- `approve`/`reject` ne vérifient **pas** le rôle : la route est réservée au responsable (§7) et aucun autre
  appelant (propositions, assistant) n'y a accès. Seule la règle qui **dépend des données** (montant) est dans
  l'entité, car `SecurityConfig` ne voit que l'URL.

### 4.3 Déroulé d'une action (exemple : approuver)

```mermaid
sequenceDiagram
    participant F as Front (responsable)
    participant SC as SecurityConfig
    participant C as PurchaseOrderController
    participant A as PurchaseOrderApprovalService
    participant P as PurchaseOrderService
    participant E as PurchaseOrder (entité)
    participant N as NotificationService

    F->>SC: POST /api/purchase-orders/42/approve
    SC-->>F: 403 si le rôle n'est pas RESPONSABLE
    SC->>C: requête autorisée
    C->>A: approve(42, "responsable")
    A->>P: getOrderForUpdate(42) (SELECT … FOR UPDATE)
    A->>E: approve(rita, maintenant, aujourd'hui + délai)
    E-->>A: 409 si le statut n'est pas PENDING_APPROVAL
    A->>P: toDetail(order)
    A->>N: markOrderNotificationsAsRead(42, APPROVAL_REQUESTED)
    A->>N: notifyOrderApproved(detail)
    A-->>C: PurchaseOrderDetail
    C-->>F: 200
```

Tout dans **une transaction** : si la notification échoue, l'approbation est annulée avec elle (même principe
que `THRESHOLD_REACHED` dans la transaction du mouvement). Le DTO est construit **avant** les appels aux
notifications (voir §8.3, requête de mise à jour).

Graphe de dépendances sans cycle : `order → notification` (le `NotificationService` ne dépend que de son
repository et de l'horloge), `notification(Check) → order`, `dashboard → order, notification`.

---

## 5. Configuration

| Fichier | Ajout |
|---|---|
| `application.yaml` | `app.orders.approval-threshold: ${ORDER_APPROVAL_THRESHOLD:500.00}` avec le commentaire « Montant total (euros, hors taxes) au-delà duquel un bon doit être approuvé par un responsable ». |
| `.env.example` | `# ORDER_APPROVAL_THRESHOLD=500.00` commenté, avec la même explication. |
| `docker-compose.yml` | `ORDER_APPROVAL_THRESHOLD: ${ORDER_APPROVAL_THRESHOLD:-500.00}` dans `backend.environment`. |
| `src/test/resources/application.properties` | `app.orders.approval-threshold=500.00` : les tests ne doivent jamais reprendre la valeur d'un `.env` local. |

Le seuil n'est écrit **nulle part ailleurs** dans le code : le backend l'expose dans le détail d'un bon
(`approvalThreshold`) et dans les consignes de l'assistant ; le front l'affiche sans le connaître.
Seule exception assumée : le bon de démo du seed est dimensionné pour dépasser 500 € (§11).

---

## 6. Contrat d'API REST (figé)

Préfixe `/api/purchase-orders`. Toutes les actions renvoient le bon à jour (`PurchaseOrderDetail`, 200).
Les erreurs gardent le format `ApiError { status, message, fieldErrors }`.

### 6.1 Routes nouvelles ou modifiées

| Méthode et URL | Corps | Rôles | Réponse | Erreurs |
|---|---|---|---|---|
| `POST /` (création manuelle, modifiée) | `{"supplierId": N}` | M, R | 201 `PurchaseOrderDetail` (`DRAFT`) | 404 fournisseur ; **409** le fournisseur a déjà un bon en préparation (`DRAFT` ou `PENDING_APPROVAL`) |
| `POST /{id}/validate` (modifiée) | aucun | M, R | 200 `PurchaseOrderDetail` (`VALIDATED`) | 404 ; 409 statut / lignes / fournisseur ; **403** M et total > seuil |
| `POST /{id}/submit` | aucun | M, R | 200 (`PENDING_APPROVAL`) | 404 ; 409 statut / lignes / fournisseur / total ≤ seuil |
| `POST /{id}/withdraw` | aucun | M, R | 200 (`DRAFT`) | 404 ; 409 statut |
| `POST /{id}/approve` | aucun | R | 200 (`VALIDATED`) | 403 rôle ; 404 ; 409 statut / lignes / fournisseur |
| `POST /{id}/reject` | `{"reason": "…"}` | R | 200 (`DRAFT`, motif renseigné) | 403 rôle ; 400 motif ; 404 ; 409 statut |
| `POST /{id}/cancel` (droits modifiés) | aucun | **R** | inchangé | **403 pour M** ; le reste inchangé |
| `GET /?status=PENDING_APPROVAL` | — | M, R | page de `PurchaseOrderSummary` (tri inchangé) | 400 statut inconnu |
| `POST /api/suppliers`, `PUT /api/suppliers/{id}`, `DELETE /api/suppliers/{id}` | inchangé | **R** | inchangé | **403 pour M** |

Ordre de contrôle : la **route** d'abord (403 de rôle, avant même de lire le bon : un magasinier qui annule un
brouillon reçoit 403 et non 409), puis le bon (404), puis l'entité (409, puis 403 de montant pour `validate`).

### 6.2 Messages d'erreur (texte exact)

`<réf>` = référence du bon, `<statut>` = libellé français du statut actuel, montants au format
`FrenchFormat.amount` (« 1 234,50 € »).

| Cas | Code | Message |
|---|---|---|
| Rôle insuffisant pour la route | 403 | `Accès refusé : droits insuffisants` (existant, `SecurityErrorHandler`) |
| Magasinier valide au-delà du seuil | 403 | `Le bon <réf> s'élève à <total>, au-delà du seuil d'approbation de <seuil> : seul un responsable peut le valider. Soumettez-le à son approbation.` |
| Soumettre sous le seuil | 409 | `Le bon <réf> s'élève à <total>, sans dépasser le seuil d'approbation de <seuil> : validez-le directement.` |
| Soumettre un bon vide | 409 | `Le bon <réf> ne contient aucune ligne : il ne peut pas être soumis à approbation` |
| Valider un bon vide | 409 | inchangé : `Le bon <réf> ne contient aucune ligne : il ne peut pas être validé` |
| Valider : mauvais statut | 409 | inchangé : `Le bon <réf> a le statut « <statut> » : seul un brouillon peut être validé` |
| Soumettre : mauvais statut | 409 | `Le bon <réf> a le statut « <statut> » : seul un brouillon peut être soumis à approbation` |
| Approuver : mauvais statut | 409 | `Le bon <réf> a le statut « <statut> » : seul un bon à approuver peut être approuvé` |
| Refuser : mauvais statut | 409 | `Le bon <réf> a le statut « <statut> » : seul un bon à approuver peut être refusé` |
| Retirer : mauvais statut | 409 | `Le bon <réf> a le statut « <statut> » : seule une demande d'approbation en attente peut être retirée` |
| Modifier / supprimer un bon à approuver | 409 | inchangé : `Le bon <réf> a le statut « à approuver » : seul un brouillon peut être modifié ou supprimé` |
| Produit qui a changé de fournisseur (valider, soumettre, approuver) | 409 | inchangé (`Le produit « … » n'est pas fourni par …`) |
| Motif absent ou blanc | 400 | `Données invalides`, `fieldErrors.reason` = `Le motif du refus est obligatoire` |
| Création manuelle, le fournisseur a un brouillon (cité en priorité) | 409 | `Le fournisseur <fournisseur> a déjà un bon en préparation (<réf>, brouillon) : complétez-le plutôt que d'en créer un second.` |
| Création manuelle, le fournisseur n'a qu'un bon à approuver | 409 | `Le fournisseur <fournisseur> a déjà un bon en préparation (<réf>, à approuver) : attendez la décision du responsable ou retirez la demande pour le compléter, plutôt que d'en créer un second.` |
| Motif trop long (> 500) | 400 | `Données invalides`, `fieldErrors.reason` = `Le motif ne peut pas dépasser 500 caractères` |

### 6.3 DTO des bons de commande

Champs **ajoutés** (les champs existants ne changent ni de nom ni de type).

`PurchaseOrderSummary` (liste, propositions, tableau de bord) :

| Champ | Type JSON | Sens |
|---|---|---|
| `submittedAt` | string ISO-8601 UTC ou `null` | Dernière soumission à approbation ; `null` si le bon n'a jamais été soumis. |

`PurchaseOrderDetail` (détail et réponse de toutes les actions) = champs de `PurchaseOrderSummary` (dont
`submittedAt`) + champs existants + :

| Champ | Type JSON | Sens |
|---|---|---|
| `submittedByName` | string ou `null` | Auteur de la dernière soumission (`null` si jamais soumis ou compte supprimé). |
| `validatedByName` | string ou `null` | Qui a validé ou approuvé ; `null` avant validation et pour les bons validés avant l'étape 8b. |
| `rejectedAt` | string ISO-8601 ou `null` | Dernier refus. |
| `rejectedByName` | string ou `null` | Auteur du dernier refus. |
| `rejectionReason` | string ou `null` | Motif du dernier refus (≤ 500 caractères). |
| `approvalRequired` | boolean | `totalAmount > approvalThreshold`, calculé par le serveur (tous statuts). |
| `approvalThreshold` | number (2 décimales) | Seuil configuré, pour l'affichage. |

Exemple — réponse de `POST /api/purchase-orders/412/reject` :

```json
{
  "id": 412,
  "reference": "BC-2026-0412",
  "supplierId": 5,
  "supplierName": "Matériaux Laser Wallonie",
  "status": "DRAFT",
  "createdAt": "2026-11-28T08:12:40.123456Z",
  "validatedAt": null,
  "expectedDeliveryDate": null,
  "late": false,
  "lineCount": 2,
  "totalAmount": 569.00,
  "submittedAt": "2026-11-29T09:05:00.000000Z",
  "createdByName": "Marc Magasinier",
  "supplierEmail": "commandes@materiaux-laser.be",
  "supplierLeadTimeDays": 5,
  "submittedByName": "Marc Magasinier",
  "validatedByName": null,
  "rejectedAt": "2026-11-30T07:41:12.000000Z",
  "rejectedByName": "Rita Responsable",
  "rejectionReason": "150 panneaux, c'est trop : le projet client n'en demande que 100.",
  "approvalRequired": true,
  "approvalThreshold": 500.00,
  "lines": [ "… inchangé …" ]
}
```

Corps de `POST /{id}/reject` (`RejectPurchaseOrderRequest`) : `{ "reason": "texte, 1 à 500 caractères" }`.
Le serveur enregistre le motif sans les espaces de début et de fin.

### 6.4 Statuts

`PurchaseOrderStatus` gagne `PENDING_APPROVAL` (libellé serveur « à approuver », libellé écran « À approuver »).
Le paramètre `status` de la liste l'accepte sans autre changement.

### 6.5 Tableau de bord — `GET /api/dashboard`

`DashboardCounters` gagne **`pendingApprovalOrders`** (number) : bons au statut `PENDING_APPROVAL`, même valeur
pour les deux rôles. Ordre des champs : `outOfStock, critical, toOrder, draftOrders, pendingApprovalOrders,
ordersAwaitingDelivery, lateDeliveries, unreadNotifications`.
`unreadNotifications` compte désormais les notifications **visibles par le rôle connecté** (§8.1).
Aucune autre modification de `DashboardResponse`.

### 6.6 Notifications — `/api/notifications`

Routes et DTO inchangés. Changements :
- `type` accepte `APPROVAL_REQUESTED`, `ORDER_APPROVED`, `ORDER_REJECTED` (avec `purchaseOrderId` renseigné,
  `productId` null) ;
- liste, compteur, « tout marquer comme lu » ne portent que sur les notifications **visibles par le rôle**
  connecté ; `POST /{id}/read` d'une notification non visible → **404** `Notification introuvable (id N)`.
- `targetRole` n'est **pas** exposé : le front n'en a pas besoin.

---

## 7. Droits par route

Toutes les routes exigent d'être connecté (401 sinon). Tableau complet des routes concernées par l'étape :

| Route | MAGASINIER | RESPONSABLE | Où c'est vérifié |
|---|---|---|---|
| `GET /api/purchase-orders`, `GET /{id}`, `GET /{id}/pdf` | oui | oui | — |
| `POST /api/purchase-orders`, `/proposals`, lignes (`POST`/`PUT`/`DELETE /{id}/lines…`), `DELETE /{id}` | oui | oui | — |
| `POST /{id}/validate` | oui si total ≤ seuil | oui | entité `PurchaseOrder.validate` (403) |
| `POST /{id}/submit`, `POST /{id}/withdraw` | oui | oui | — |
| `POST /{id}/approve`, `POST /{id}/reject` | **non** | oui | `SecurityConfig` |
| `POST /{id}/cancel` | **non** | oui | `SecurityConfig` |
| `POST /{id}/receptions`, `POST /{id}/close` | oui | oui | — |
| `GET /api/suppliers`, `GET /api/suppliers/{id}` | oui | oui | — |
| `POST /api/suppliers`, `PUT /api/suppliers/{id}`, `DELETE /api/suppliers/{id}` | **non** | oui | `SecurityConfig` |
| `/api/products/**`, `/api/stock-movements/**` | oui | oui | inchangé |
| `/api/users/**` | non | oui | inchangé |
| `/api/assistant/**` | oui | oui | inchangé (l'IA ne prépare que des brouillons) |

Règles à ajouter dans `SecurityConfig`, **avant** `anyRequest().authenticated()` (motifs à un segment `*`) :

```java
.requestMatchers("/api/users/**").hasRole("RESPONSABLE")
.requestMatchers(HttpMethod.POST, "/api/purchase-orders/*/approve", "/api/purchase-orders/*/reject",
        "/api/purchase-orders/*/cancel").hasRole("RESPONSABLE")
.requestMatchers(HttpMethod.POST, "/api/suppliers").hasRole("RESPONSABLE")
.requestMatchers(HttpMethod.PUT, "/api/suppliers/*").hasRole("RESPONSABLE")
.requestMatchers(HttpMethod.DELETE, "/api/suppliers/*").hasRole("RESPONSABLE")
.anyRequest().authenticated()
```

Pourquoi `SecurityConfig` plutôt que `@PreAuthorize` : c'est la convention existante (`/api/users/**`) ; toutes
les règles « ce rôle n'a jamais accès à cette route » se lisent ainsi à un seul endroit. Seule la règle qui
dépend des données (le montant) est dans l'entité.

---

## 8. Notifications

### 8.1 Ciblage par rôle : nécessaire, et simple

Les notifications sont aujourd'hui communes et leur état « lue » est partagé. Garder ce fonctionnement pour la
demande d'approbation poserait un vrai problème : le magasinier qui fait « Tout marquer comme lu » chaque
matin effacerait l'alerte **destinée au responsable**. D'où une colonne facultative `target_role` :

- `NULL` : visible par tous (les trois types existants, **inchangés**) ;
- `RESPONSABLE` / `MAGASINIER` : visible seulement par ce rôle. L'état « lue » reste partagé **au sein du rôle**
  (deux responsables : l'un approuve, l'alerte est traitée pour les deux), cohérent avec l'existant.

Un ciblage par **utilisateur** (`user_id`) n'est pas nécessaire : l'atelier a un seul stock et une petite
équipe ; le motif du refus est de toute façon affiché sur le bon.

Visibilité pour le rôle `r` : `target_role IS NULL OR target_role = r`. Elle s'applique à la liste, au compteur
de non lues (cloche et tableau de bord), à « tout marquer comme lu » et au marquage d'une notification (404 si
non visible).

### 8.2 Types, destinataires et textes

Textes construits dans `NotificationMessages` à partir du `PurchaseOrderDetail` (comme `lateDelivery` à partir
du résumé). Longueur maximale calculée : référence 20, fournisseur 100, nom 100, montant ≤ 15 → ≤ 280 caractères
(colonne : 300).

| Type | Créée quand | Destinataire | Texte |
|---|---|---|---|
| `APPROVAL_REQUESTED` | soumission | `RESPONSABLE` | `Bon BC-2026-0412 de Matériaux Laser Wallonie à approuver (569,00 €), soumis par Marc Magasinier.` |
| `ORDER_APPROVED` | approbation | `MAGASINIER` | `Bon BC-2026-0412 de Matériaux Laser Wallonie approuvé par Rita Responsable : il peut être envoyé au fournisseur.` |
| `ORDER_REJECTED` | refus | `MAGASINIER` | `Bon BC-2026-0412 de Matériaux Laser Wallonie refusé par Rita Responsable : motif à consulter dans le bon.` |

Gabarits : `"Bon %s de %s à approuver (%s), soumis par %s."`, `"Bon %s de %s approuvé par %s : il peut être
envoyé au fournisseur."`, `"Bon %s de %s refusé par %s : motif à consulter dans le bon."`. Nom inconnu (compte
supprimé) : `un utilisateur`. Le motif n'est **pas** recopié dans la notification (longueur bornée, et le bon
est la seule source de vérité). Validation directe, retrait : aucune notification (la personne a agi elle-même).

### 8.3 Anti-doublon et marquage automatique

- **Anti-doublon inchangé** : pas de création s'il existe une notification **non lue** du même type pour le
  même bon (`existsByTypeAndPurchaseOrderIdAndReadFalse`, déjà présent).
- **Nouveau — une notification dont l'action est faite est marquée lue**, dans la même transaction :
  - approuver, refuser ou retirer → les `APPROVAL_REQUESTED` non lues du bon sont marquées lues (la cloche du
    responsable ne garde pas une demande déjà traitée) ;
  - soumettre ou valider directement → les `ORDER_REJECTED` non lues du bon sont marquées lues (le magasinier
    a corrigé le bon refusé ; une validation directe ne crée toujours aucune notification).
  Conséquence voulue : après un refus puis une nouvelle soumission, une nouvelle `APPROVAL_REQUESTED` est bien
  créée (l'ancienne est lue, l'anti-doublon ne bloque pas).
- Implémentation : `NotificationRepository.markReadByPurchaseOrderAndType(Long orderId, NotificationType type)`,
  `@Modifying(flushAutomatically = true, clearAutomatically = false)`. **Pas** de `clearAutomatically` : vider
  le contexte de persistance détacherait le bon en cours de modification dans la même transaction.
- Concurrence : toutes ces écritures ont lieu sous le verrou du bon (`getOrderForUpdate`) : deux actions sur le
  même bon s'exécutent l'une après l'autre, donc l'anti-doublon ne peut pas être contourné.

### 8.4 API du `NotificationService` (signatures)

```java
PageResponse<NotificationResponse> search(Role role, boolean unreadOnly, int page, int size)
long countUnread(Role role)
NotificationResponse markAsRead(Long id, Role role)          // 404 si absente ou non visible
int markAllAsRead(Role role)
boolean notifyApprovalRequested(PurchaseOrderDetail order)   // cible RESPONSABLE
boolean notifyOrderApproved(PurchaseOrderDetail order)       // cible MAGASINIER
boolean notifyOrderRejected(PurchaseOrderDetail order)       // cible MAGASINIER
void markOrderNotificationsAsRead(Long orderId, NotificationType type)
```

Entité `Notification` : champ `targetRole` (`Role`, `@Enumerated(STRING)`, nullable, non modifiable) ; fabrique
`forPurchaseOrder(type, message, orderId, targetRole, createdAt)` (l'actuelle, sans rôle, reste pour
`LATE_DELIVERY`). Requêtes du repository : `search`, `countByReadFalse`, `markAllAsRead` reçoivent le rôle ;
ajout de `findVisibleById(id, role)`.

---

## 9. Écrans (Angular)

### 9.1 Modèles TypeScript (miroir exact du §6)

`shared/models/purchase-order.ts` :
- `PurchaseOrderStatus` + `'PENDING_APPROVAL'` ; `PURCHASE_ORDER_STATUS_LABELS.PENDING_APPROVAL = 'À approuver'` ;
  `PURCHASE_ORDER_STATUS_BADGES.PENDING_APPROVAL = 'badge--warning'`.
- `PurchaseOrderSummary.submittedAt: string | null`.
- `PurchaseOrderDetail` : `submittedByName`, `validatedByName`, `rejectedAt`, `rejectedByName`,
  `rejectionReason` (`string | null`), `approvalRequired: boolean`, `approvalThreshold: number`.
- `RejectPurchaseOrderRequest { reason: string }` ; `REJECTION_REASON_MAX_LENGTH = 500`.
- Fonction pure, testée, **miroir des règles serveur** (le serveur reste seul juge) :

```ts
export interface OrderActions {
  edit: boolean; delete: boolean; validate: boolean; submit: boolean; withdraw: boolean;
  approve: boolean; reject: boolean; cancel: boolean; receive: boolean; close: boolean; exportPdf: boolean;
}
export function availableActions(order: PurchaseOrderDetail, role: Role): OrderActions
```

`shared/models/notification.ts` : trois types, icônes et libellés (`APPROVAL_REQUESTED` « Bon à approuver »,
`ORDER_APPROVED` « Bon approuvé », `ORDER_REJECTED` « Bon refusé ») ; icônes proposées `pending_actions`,
`task_alt`, `assignment_return` (vérifier leur présence dans la police embarquée). `notificationLink` fonctionne
déjà (le `purchaseOrderId` mène au bon).

`shared/models/dashboard.ts` : `DashboardCounters.pendingApprovalOrders` ; `CounterCard.queryParams?` ;
`counterCardsFor(role: Role | undefined): CounterCard[]` remplace l'usage direct de `COUNTER_CARDS`.

`core/auth/auth.service.ts` : `readonly isResponsable = computed(() => this.user()?.role === 'RESPONSABLE')`.

`features/orders/purchase-order.service.ts` : `submit(id)`, `withdraw(id)`, `approve(id)`,
`reject(id, request)` (même forme que `validate`/`cancel`).

### 9.2 Détail d'un bon — boutons selon le rôle et le statut

`availableActions` (et donc l'écran) :

| Statut | MAGASINIER | RESPONSABLE |
|---|---|---|
| `DRAFT`, total ≤ seuil | Supprimer · lignes · **Valider le bon** | idem |
| `DRAFT`, total > seuil | Supprimer · lignes · **Soumettre à approbation** (plein) + aide « Au-delà de 500,00 €, un responsable doit approuver ce bon. » | Supprimer · lignes · **Valider le bon** (confirmation : « Ce bon dépasse le seuil d'approbation (500,00 €) : en le validant, vous l'approuvez. ») |
| `PENDING_APPROVAL` | **Retirer la demande** (contour) | **Refuser** (contour rouge, ouvre le dialogue de refus) · **Approuver** (plein, confirmation avec la date de livraison prévue) |
| `VALIDATED` | PDF · Réceptionner | **Annuler le bon** · PDF · Réceptionner |
| `PARTIALLY_RECEIVED` | PDF · Solder · Réceptionner | idem |
| `RECEIVED`, `CLOSED` | PDF | PDF |
| `CANCELLED` | — | — |

Montants affichés à partir de `approvalThreshold` (jamais écrits en dur). Le bouton « Soumettre » apparaît dès
que `approvalRequired` devient vrai (le bon renvoyé par chaque modification de ligne est à jour).

**Bandeaux** (sous l'en-tête, nouvelle classe `.notice` avec variantes `--info` et `--warning` dans
`styles/_cards.scss`, couleurs issues de `_tokens.scss`, icône + texte, `role="status"`) :
- `DRAFT` avec `rejectionReason` → `.notice--warning` : « Refusé par Rita Responsable le 30/11/2026 à 08:41 :
  « motif » — corrigez le bon puis validez-le ou soumettez-le de nouveau. »
- `PENDING_APPROVAL` → `.notice--info` : magasinier : « Soumis le … : en attente de l'approbation d'un
  responsable. Le bon n'est plus modifiable ; retirez la demande pour le corriger. » ; responsable : « Soumis par
  Marc Magasinier le … pour 569,00 € (seuil : 500,00 €). » ; si `rejectionReason` : ligne « Refus précédent : « … » ».

**Grille d'informations** : la case « Validé le » devient « Validé » : « le 30/11/2026 à 09:12 » et, en
dessous, « par Rita Responsable » (ligne omise si `validatedByName` est null, cas des bons antérieurs à l'étape 8b).

**Dialogue de refus** `features/orders/reject-dialog/` (même modèle que `reception-dialog` : il enregistre
lui-même et renvoie le bon à jour) : titre « Refuser le bon BC-… », zone de texte « Motif du refus (visible par
le magasinier) », obligatoire, 500 caractères avec compteur, bouton « Refuser le bon » (danger).

**Erreurs** : `handleActionError` recharge aussi le bon sur **403** (ex. seuil modifié entre-temps : le bouton
affiché n'est plus le bon).

### 9.3 Liste des bons

- Filtre « À approuver » (`PENDING_APPROVAL`) ajouté juste après « Brouillons » dans `STATUS_FILTERS`.
- Lecture du paramètre d'URL `?status=` à l'ouverture de la page (valeur inconnue ignorée) : le compteur du
  tableau de bord y mène directement.
- Ligne d'un bon à approuver : sous la pastille, « soumis le jj/mm » (`submittedAt`).

### 9.4 Tableau de bord

`counterCardsFor(role)` ajoute une carte, route `/orders`, `queryParams: { status: 'PENDING_APPROVAL' }` :
- **Responsable** : « Bons à approuver », icône `pending_actions`, ton `warning`, placée **en tête des cartes
  achats** (avant « Brouillons à valider ») : mise en évidence ;
- **Magasinier** : « En attente d'approbation », même icône, ton `primary`, après « Brouillons à valider ».

Sept cartes : grille `counters--seven` (7 colonnes si la place le permet, sinon 4 + 3, 2 colonnes sur
téléphone) dans `_cards.scss` / `_breakpoints.scss`.

### 9.5 Fournisseurs (lecture seule pour le magasinier)

`suppliers.ts` : `canManage = authService.isResponsable`. Si faux : pas de bouton « Nouveau fournisseur », pas
de colonne « Actions » (colonnes calculées), sous-titre « Consultation seule : la gestion des fournisseurs est
réservée au responsable. » Produits : inchangé.

### 9.6 Notifications

Aucun changement de page ni de store : le serveur filtre déjà par rôle. Seuls les trois types sont ajoutés aux
modèles (§9.1).

---

## 10. Assistant IA

Règle inchangée : l'IA ne fait que **lire** et préparer des **brouillons** (ADR 0001). Aucun outil ne soumet,
n'approuve, ne refuse, ne retire ni n'annule.

| Élément | Changement |
|---|---|
| `getOpenOrders` → `OpenOrders` | + `pendingApprovalCount` (long) et `pendingApproval` (liste ≤ `MAX_PENDING_APPROVAL_ORDERS = 10`, plus récents d'abord). `OpenOrder` + `submittedAt` (AAAA-MM-JJ, null sauf bon soumis). Description : « Bons de commande en cours : bons attendus (validés ou partiellement reçus) avec les retards en tête, bons soumis qui attendent l'approbation d'un responsable (« Quels bons attendent mon approbation ? ») et brouillons. Renvoie au plus 20 bons attendus, 10 bons à approuver et 10 brouillons. » |
| `getStockOverview` → `StockOverview` | + `pendingApprovalOrders`. Lit `dashboardService.getDashboard(turn.role())`. |
| `getOrderDetail` → `OrderDetail` | + `approvalRequired`, `submittedAt` (AAAA-MM-JJ), `rejectionReason` (texte saisi : donnée, jamais consigne — règle 3 existante). |
| `AssistantTurn` | + `role` (déjà connu d'`AssistantService`, qui charge l'utilisateur pour les consignes). |
| `AssistantPrompts.systemPrompt` | + paramètre `BigDecimal approvalThreshold` ; ligne de CONTEXTE : `- Seuil d'approbation des bons de commande : 500,00 € (au-delà, le magasinier soumet le bon et un responsable l'approuve ou le refuse ; un responsable peut le valider directement).` |
| Règle 4 | « Tu ne valides, ne soumets, n'approuves, ne refuses, n'annules, ne supprimes et ne réceptionnes aucun bon ; … » |
| Règle 5 (phrase recopiée) | « Ce brouillon doit être vérifié puis validé dans la page Bons de commande (au-delà du seuil d'approbation, il est soumis à un responsable). » |
| `DRAFT_READY` | « Brouillon prêt : il doit être vérifié puis validé dans la page « Bons de commande » (au-delà du seuil d'approbation, il est soumis à un responsable). » |
| `prepareDraftOrder` | Aucun changement de code : il profite de la règle « produit déjà dans un bon à approuver = ignoré » (§2.2). |
| `StatusLabels` | Rien : le libellé vient de l'énumération (« à approuver »). |

`AssistantService` lit le seuil via `purchaseOrderService.approvalThreshold()`.

---

## 11. Données de démo

**Oui, un bon « À approuver » est ajouté** : il rend le compteur, le filtre et la cloche du responsable
parlants dès la connexion, sans préparer la démo à la main. Le parcours complet (soumettre, refuser, corriger,
approuver) reste montré **en direct**.

Contenu (dans `database/seed/R__demo_data.sql`, **à l'intérieur** du bloc `DO $demo$`, donc chargé uniquement
dans une base vide : l'idempotence est préservée) :

- table temporaire `demo_pending_orders (supplier_name, sku, quantity)` : `('Matériaux Laser Wallonie',
  'BOI-PEU-3MM', 150)`, `('Matériaux Laser Wallonie', 'ACR-3MM-CLR', 10)` → 150 × 3,20 + 10 × 8,90 =
  **569,00 €** (> 500 € par défaut ; multiples du conditionnement 10 et 5). Histoire : le gros projet client
  (consommation inhabituelle du peuplier) a poussé le magasinier à préparer une grosse commande ;
- inséré dans `demo_orders` **après** le bloc des bons ouverts (l'`UPDATE` des dates historiques ne doit pas le
  toucher), avec `status = 'PENDING_APPROVAL'`, `created_at = now() - 2 jours`, `created_by = magasinier`,
  `submitted_at = now() - 1 jour`, `submitted_by = magasinier`, `validated_at` / `expected_delivery_date` nuls ;
  lignes au prix actuel (`p.unit_price`), aucune quantité reçue, aucune justification ; numéroté avec les autres
  (`v_order_count` le compte) ;
- `demo_orders` et l'`INSERT INTO purchase_orders` gagnent `submitted_at` et `submitted_by` ;
- une notification `APPROVAL_REQUESTED`, `target_role = 'RESPONSABLE'`, non lue, `created_at = submitted_at`,
  message au **même format** que `NotificationMessages.approvalRequested` (montant
  `replace(to_char(total, 'FM999990.00'), '.', ',') || ' €'`, suffisant sous 1 000 €) — même principe que le motif
  « Réception du bon … » recopié du service ;
- `validated_by` reste NULL pour tout l'historique (aucune règle d'approbation n'existait).

Effets à vérifier : aucun mouvement de stock, donc les contrôles finaux du seed restent vrais ; le produit
`BOI-PEU-3MM` n'est plus proposé par la génération (il est « déjà prévu ») — ce qui illustre la règle. Aucun
test existant ne cite `BOI-PEU-3MM` ni `ACR-3MM-CLR` ; les tests comparent les chiffres à l'API plutôt qu'à des
constantes, mais le test-engineer relance toute la suite après la modification du seed.

Base existante : Flyway rejoue le seed (son contenu change) **après** V8, mais le bloc s'arrête dès qu'il trouve
des produits. Pour voir le bon de démo : `docker compose down -v` puis `docker compose up`.

---

## 12. Parcours de démonstration (proposé pour `docs/` à l'étape 9)

1. Responsable : tableau de bord → « Bons à approuver : 1 », cloche → bon BC-… de Matériaux Laser Wallonie.
2. Il le **refuse** : « 150 panneaux, c'est trop : le projet n'en demande que 100 ».
3. Magasinier : cloche « refusé » → bandeau avec le motif → passe à 100 panneaux (409,00 €) → **Valider** lui-même.
4. Magasinier : génère les propositions, monte une quantité au-delà de 500 € → « Valider » est remplacé par
   « Soumettre » ; tentative directe par l'API → 403 (Swagger).
5. Assistant : « Quels bons attendent mon approbation ? ».

---

## 13. Plan de tests

### 13.1 Nouveaux tests backend

| Niveau | Classe | Cas |
|---|---|---|
| Unitaire (entité) | `PurchaseOrderApprovalTest` | Matrice des transitions : chaque action depuis chaque statut (permis / 409) ; validate M ≤ seuil OK, M > seuil 403 (statut inchangé), R > seuil OK + `validatedBy` ; égalité au seuil = pas d'approbation ; submit ≤ seuil 409, vide 409 ; approve revérifie le fournisseur des produits ; reject motif blanc 400 ; withdraw conserve `submitted*` ; ordre des contrôles (bon déjà validé + magasinier → 409, pas 403). |
| Unitaire (service, Mockito) | `PurchaseOrderApprovalServiceTest` | Verrou demandé (`getOrderForUpdate`) pour chaque action ; notification créée et marquage automatique (§8.3) pour chaque transition ; aucune notification pour validate / withdraw ; motif nettoyé (`strip`). |
| Unitaire | `NotificationMessagesTest` | Trois textes exacts ; nom null → « un utilisateur » ; longueur ≤ 300 avec noms de 100 caractères. |
| Intégration (MockMvc + Testcontainers) | `PurchaseOrderApprovalIntegrationTest` | Parcours complets avec les deux comptes : soumettre (M) → bon à approuver, notification visible par R seulement (`unread-count`) ; lignes / suppression → 409 ; approuver (R) → `VALIDATED`, `validatedByName`, livraison prévue, notification de R lue, `ORDER_APPROVED` visible par M seulement ; refuser sans motif / blanc / 501 caractères → 400 `fieldErrors.reason` ; refuser → `DRAFT` + motif ; correction sous le seuil → validate M 200 ; nouvelle soumission → `ORDER_REJECTED` lue, nouvelle demande créée ; retirer → `DRAFT` ; M approve / reject / cancel → 403 ; filtre `?status=PENDING_APPROVAL`. Montants obtenus avec le seed (ex. 300 × `CON-MDF-3MM` à 2,35 € = 705,00 €). |
| Intégration | `PurchaseOrderConcurrencyIntegrationTest` (ajout) | Approbation et retrait simultanés du même bon : un 200, un 409. |
| Intégration | `SupplierIntegrationTest` (ajout) | M : `GET` 200, `POST`/`PUT`/`DELETE` 403 ; R : CRUD complet. |
| Intégration | `NotificationIntegrationTest` (ajout) | Visibilité par rôle (liste, compteur, read-all ne touche que le visible, `POST /{id}/read` non visible → 404) ; types existants toujours visibles par tous. |
| Intégration | `OrderProposalIntegrationTest` (ajout) | Produit d'un bon à approuver ignoré ; le bon à approuver n'est pas complété ; un nouveau brouillon est créé pour les autres produits du fournisseur ; `previewProposals.alreadyInDraft` vrai pour lui. |
| Intégration | `DashboardIntegrationTest` (ajout) | `pendingApprovalOrders` = total de `?status=PENDING_APPROVAL` ; `unreadNotifications` diffère selon le rôle quand une demande est en attente. |
| Base | `PurchaseOrderApprovalTableIntegrationTest` (SQL direct, comme `WeeklyReportTableIntegrationTest`) | `PENDING_APPROVAL` sans `submitted_at` refusé ; motif sans date de refus refusé ; motif blanc refusé ; `target_role` inconnu refusé. |
| Seed | dans `PurchaseOrderListIntegrationTest` ou dédié | Un bon `PENDING_APPROVAL` de Matériaux Laser Wallonie, total > seuil, et sa notification non lue pour R. |
| IA | `AssistantToolsIntegrationTest`, `AssistantToolsTest`, `AssistantPromptsTest` | `getOpenOrders` liste le bon à approuver (≤ 10, total) ; `getStockOverview.pendingApprovalOrders` ; `OrderDetail.rejectionReason` ; phrase de la règle 5 et `DRAFT_READY` ; ligne de seuil dans les consignes ; aucun outil d'écriture ajouté (introspection des `@Tool`). |

### 13.2 Tests existants à adapter (le comportement change, ce n'est pas une régression)

- `SupplierIntegrationTest.crud_createReadUpdateDelete` : jeton **responsable**.
- `PurchaseOrderIntegrationTest` : création / suppression de fournisseur (≈ l. 335-343) en responsable ;
  `cancel_draft_returns409…` (≈ l. 295) : annuler en **responsable** (un magasinier reçoit désormais 403 avant le 409).
- `ReceptionIntegrationTest` (≈ l. 243, annulation) : jeton responsable.
- `PurchaseOrderConcurrencyIntegrationTest`, `PurchaseOrderServiceTest` : `validate` déplacé dans
  `PurchaseOrderApprovalService.validate(id, username)`.
- `OrderProposalServiceTest` : `findDraftsNewestFirst` → `findByStatusesNewestFirst(IN_PREPARATION)`.
- `DashboardServiceTest`, `DashboardIntegrationTest`, `NotificationServiceTest`, `NotificationIntegrationTest`,
  `NotificationCheckServiceTest` : paramètre `Role`, nouveau compteur.
- `AssistantPromptsTest` (phrase de la règle 5, signature), `AssistantToolsTest` (`DRAFT_READY`, records),
  `AssistantServiceTest` (`AssistantTurn` avec rôle), `AssistantToolsIntegrationTest` (compteurs).
- Front : `orders.spec.ts`, `purchase-order.service.spec.ts`, `purchase-order.spec.ts`, `dashboard.spec.ts`,
  `notification.spec.ts`.

### 13.3 Front

- `purchase-order.spec.ts` : `availableActions` pour **chaque** ligne du tableau du §9.2 (les deux rôles).
- `dashboard.spec.ts` : `counterCardsFor('RESPONSABLE')` (carte en tête, ton `warning`) / `'MAGASINIER'`.
- `notification.spec.ts` : icônes, libellés et lien des trois types.
- `purchase-order.service.spec.ts` : `submit`, `withdraw`, `approve`, `reject` (URL, verbe, corps).
- Composants : détail (boutons selon rôle et statut, bandeaux, rechargement sur 403), dialogue de refus
  (motif obligatoire, 500 caractères), liste (filtre « À approuver », `?status=`), fournisseurs (pas de
  boutons pour le magasinier).

### 13.4 Recette navigateur (fin d'étape)

Le parcours du §12 avec les deux comptes, après `docker compose down -v && docker compose up --build`.

---

## 14. Risques et points ouverts

1. **Pas de « quatre yeux » pour le responsable** : il valide seul ses gros bons (ADR 0005). Acceptable dans
   une petite structure ; à revoir s'il y a plusieurs responsables (exiger un approbateur différent de l'auteur).
2. **Délai d'approbation** : aucun rappel automatique si un bon attend plusieurs jours (la notification reste non
   lue et le compteur visible). Possible plus tard dans `NotificationCheckService`.
3. **Rapport hebdomadaire** : ne mentionne pas les bons à approuver (hors périmètre de l'étape).
4. **Seuil hors taxes et unique** : pas de seuil par fournisseur ni par catégorie (YAGNI).
5. **Message de démo du seed** recopie le format de `NotificationMessages` : à garder en phase si le texte change.
6. **Le seuil s'applique par bon, pas par fournisseur.** La création manuelle d'un bon est refusée (409) si le
   fournisseur a déjà un bon en préparation (brouillon ou à approuver) : on ne peut donc plus découper une grosse
   commande en deux brouillons validés chacun sous le seuil. La création manuelle prend le même verrou que la
   génération des propositions (double clic, création pendant une génération). Exception voulue : la
   **génération** des propositions (et donc `prepareDraftOrder` de l'assistant) crée un nouveau brouillon quand le
   fournisseur n'a qu'un bon à approuver ; elle répond à un besoin calculé, qui ne doit pas attendre la décision du
   responsable, et ce brouillon passe lui-même par la règle du seuil. **Limite restante, assumée** : deux bons
   validés à quelques jours d'écart pour le même fournisseur restent possibles (le cumul par fournisseur sur une
   période n'est pas contrôlé) ; pour un petit atelier, le compteur et l'historique des bons suffisent à le repérer.
7. **Génération et validation simultanées** : la génération verrouille les bons en préparation (`SELECT … FOR
   UPDATE`) avant de les lire ; une validation ou une soumission en cours la fait attendre, et elle voit ensuite le
   statut réel (un bon validé entre-temps n'est jamais complété : ses produits vont dans un nouveau brouillon).

---

## 15. Répartition du travail (ordre d'exécution)

Contrat figé : §6 (routes, DTO, messages) et §7 (droits). Le backend et le frontend avancent **en parallèle**.

1. **postgres-expert**
   - `database/migrations/V8__add_purchase_order_approval.sql` exactement selon §3.2 (commentaires en français).
   - Seed selon §11 (dans le bloc `DO`, après les bons ouverts ; numérotation ; notification).
   - Vérifier : `docker compose down -v && docker compose up -d db` puis démarrage du backend ; contrôles finaux
     du seed OK ; requêtes de contrôle (un bon `PENDING_APPROVAL`, 569,00 €, une notification pour `RESPONSABLE`).
   - Contexte utile : V4, V5, V6, `R__demo_data.sql` §9 et §11, convention de nommage des contraintes.
2. **spring-boot-expert** (peut commencer pendant la migration, en écrivant l'entité d'après §3.2)
   - a. `PurchaseOrderStatus`, entité `PurchaseOrder` (§4.2), `ForbiddenActionException` + handler 403.
   - b. `PurchaseOrderApprovalService`, `PurchaseOrderService` (seuil, `toDetail` public, compteurs),
     `PurchaseOrderMapper`, repository (`@EntityGraph`, `findByStatusesNewestFirst`), `OrderProposalService`,
     `ReceptionService`, contrôleur + `RejectPurchaseOrderRequest` + Swagger.
   - c. `SecurityConfig` (§7), `SecurityRoles`.
   - d. Notifications (§8) : entité, repository (requêtes par rôle, marquage sans `clearAutomatically`),
     service, messages, contrôleur.
   - e. Tableau de bord (§6.5) ; assistant (§10).
   - f. Configuration (§5).
   - g. Adapter les tests existants qui ne compilent plus (§13.2) pour garder `./mvnw test` vert.
   - Contexte utile : §2, §4, §6, §7, §8, §10 ; CLAUDE.md (pas de Lombok, `record` pour les DTO, commentaires en français).
3. **angular-expert** (en parallèle dès le §6 figé, réponses simulées au besoin)
   - Modèles (§9.1) dont `availableActions` et `counterCardsFor` ; `AuthService.isResponsable` ; service HTTP.
   - Détail (boutons, bandeaux `.notice`, grille, rechargement sur 403), dialogue de refus, liste (filtre,
     `?status=`), tableau de bord (7 cartes), fournisseurs en lecture seule, notifications (types).
   - Styles uniquement dans `src/styles/` (tokens, pas de couleur en dur, ni `::ng-deep` ni `!important`).
   - Contexte utile : §6, §9 ; pages `orders`, `order-detail`, `reception-dialog` (modèle de dialogue), `dashboard`, `suppliers`.
4. **test-engineer** : matrice du §13 (backend puis front), y compris les cas de concurrence et de visibilité
   des notifications ; relancer toute la suite après la modification du seed.
5. **code-reviewer** : relecture de fin d'étape. Points de contrôle : aucune transition hors entité ; toutes
   les écritures passent par `getOrderForUpdate` ; seuil lu uniquement depuis la configuration ; règles de rôle
   côté serveur (pas seulement masquées) ; aucun outil IA d'écriture ajouté ; noms identiques SQL / entité /
   DTO / TypeScript ; pas de `clearAutomatically` dans la transaction d'une action ; messages du §6.2 exacts.
   Puis recette navigateur du §12.
