-- Étape 8b : circuit d'approbation des bons de commande (conception : docs/architecture/approbation-des-bons.md).
-- Au-delà d'un seuil (configuration du backend, 500 € par défaut), le magasinier ne valide plus seul un bon :
-- il le SOUMET (nouveau statut PENDING_APPROVAL, « à approuver ») et un responsable l'APPROUVE (→ VALIDATED)
-- ou le REFUSE avec un motif (→ retour en DRAFT). Le seuil n'est pas stocké en base : il ne vit que dans la
-- configuration, et le montant d'un bon se recalcule à partir de ses lignes (prix figés depuis V4).
-- Données existantes : aucune mise à jour. Les bons validés avant cette étape gardent validated_by = NULL
-- (on ne sait pas qui les a validés) et les notifications existantes restent communes (target_role = NULL).

-- 1. Nouveau statut PENDING_APPROVAL, placé entre DRAFT et VALIDATED dans le cycle de vie.
-- Une contrainte CHECK ne se modifie pas : on la supprime puis on la recrée sous le même nom (comme V5).
-- Flyway exécute la migration dans une seule transaction : la table n'est jamais sans contrôle de statut.
ALTER TABLE purchase_orders DROP CONSTRAINT ck_purchase_orders_status;
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_status
    CHECK (status IN ('DRAFT', 'PENDING_APPROVAL', 'VALIDATED', 'PARTIALLY_RECEIVED',
                      'RECEIVED', 'CANCELLED', 'CLOSED'));

-- 2. Un bon à approuver n'est pas encore validé : comme un brouillon, il n'a ni date de validation ni date
-- de livraison prévue (elles sont fixées à l'approbation). Tous les autres statuts exigent toujours ces dates.
ALTER TABLE purchase_orders DROP CONSTRAINT ck_purchase_orders_validation_dates;
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_validation_dates
    CHECK (status IN ('DRAFT', 'PENDING_APPROVAL')
           OR (validated_at IS NOT NULL AND expected_delivery_date IS NOT NULL));

-- 3. Colonnes du circuit d'approbation.
--   submitted_at / submitted_by : dernière soumission (« Soumis par Marc le 29/11 ») ; conservées après un
--     refus ou un retrait (historique), remplacées par une nouvelle soumission.
--   validated_by : qui a engagé la dépense, par validation directe OU par approbation (pas de colonne
--     approved_by : approuver = valider en tant que responsable).
--   rejected_at / rejected_by / rejection_reason : dernier refus, affiché au magasinier sur le brouillon
--     renvoyé ; conservé comme trace même après une approbation ultérieure.
-- Auteurs facultatifs : ON DELETE SET NULL garde le bon (et son historique) si le compte est supprimé,
-- même choix que created_by (V4).
ALTER TABLE purchase_orders
    ADD COLUMN submitted_at     TIMESTAMPTZ,
    ADD COLUMN submitted_by     BIGINT CONSTRAINT fk_purchase_orders_submitted_by REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN validated_by     BIGINT CONSTRAINT fk_purchase_orders_validated_by REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN rejected_at      TIMESTAMPTZ,
    ADD COLUMN rejected_by      BIGINT CONSTRAINT fk_purchase_orders_rejected_by  REFERENCES users (id) ON DELETE SET NULL,
    ADD COLUMN rejection_reason VARCHAR(500);

-- 4. Cohérence, garantie même hors application.
-- Un bon à approuver a forcément été soumis. On contrôle la date et non l'auteur : submitted_by peut
-- devenir NULL si le compte est supprimé (ON DELETE SET NULL ci-dessus).
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_submission
    CHECK (status <> 'PENDING_APPROVAL' OR submitted_at IS NOT NULL);
-- Un refus a toujours une date ET un motif : l'un ne va pas sans l'autre.
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_rejection
    CHECK ((rejected_at IS NULL) = (rejection_reason IS NULL));
-- Le motif est obligatoire : une chaîne vide ou faite d'espaces n'en est pas un.
ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_rejection_reason
    CHECK (rejection_reason IS NULL OR btrim(rejection_reason) <> '');

-- 5. Notifications : trois nouveaux types, tous liés à un bon (purchase_order_id renseigné) :
--   APPROVAL_REQUESTED : un bon a été soumis, à destination des responsables
--   ORDER_APPROVED     : un bon a été approuvé, à destination des magasiniers
--   ORDER_REJECTED     : un bon a été refusé, à destination des magasiniers
ALTER TABLE notifications DROP CONSTRAINT ck_notifications_type;
ALTER TABLE notifications ADD CONSTRAINT ck_notifications_type
    CHECK (type IN ('THRESHOLD_REACHED', 'STOCKOUT_FORECAST', 'LATE_DELIVERY',
                    'APPROVAL_REQUESTED', 'ORDER_APPROVED', 'ORDER_REJECTED'));
-- Destinataire facultatif : NULL = visible par tous (cas des trois types existants, inchangés) ;
-- sinon visible seulement par ce rôle. Sans ce ciblage, le magasinier qui fait « Tout marquer comme lu »
-- effacerait la demande d'approbation destinée au responsable. Un CHECK sur une valeur NULL est
-- considéré comme satisfait : la contrainte n'empêche donc pas l'absence de destinataire.
ALTER TABLE notifications ADD COLUMN target_role VARCHAR(20)
    CONSTRAINT ck_notifications_target_role CHECK (target_role IN ('MAGASINIER', 'RESPONSABLE'));

-- Pas de nouvel index :
--   - idx_purchase_orders_status (V4) sert déjà au compteur et au filtre des bons PENDING_APPROVAL ;
--   - idx_notifications_purchase_order_id (V6) sert à l'anti-doublon et au marquage automatique ;
--   - pas d'index sur submitted_by / validated_by / rejected_by (comme created_by) : la suppression d'un
--     compte, seul cas qui parcourt ces colonnes, est rare et la table reste petite.
