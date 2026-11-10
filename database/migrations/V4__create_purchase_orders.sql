-- Étape 5 : bons de commande fournisseurs et leurs lignes.
-- Cycle de vie d'un bon : DRAFT (brouillon modifiable) → VALIDATED (envoyé au fournisseur)
-- → PARTIALLY_RECEIVED / RECEIVED (réception, étape 6), ou CANCELLED (annulé avant toute réception).

-- Numéro d'ordre des bons. Une séquence plutôt que « max + 1 » : deux créations simultanées
-- obtiennent toujours deux numéros différents. Le numéro sert à construire la référence BC-AAAA-NNNN.
CREATE SEQUENCE purchase_order_reference_seq;

CREATE TABLE purchase_orders (
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Référence lisible imprimée sur le bon et communiquée au fournisseur (ex. BC-2026-0001)
    reference               VARCHAR(20)  NOT NULL
        CONSTRAINT uq_purchase_orders_reference UNIQUE,
    -- Un bon s'adresse à un seul fournisseur. Pas de ON DELETE CASCADE : supprimer un fournisseur
    -- ne doit jamais effacer l'historique des commandes (la suppression est donc refusée)
    supplier_id             BIGINT       NOT NULL
        CONSTRAINT fk_purchase_orders_supplier REFERENCES suppliers (id),
    -- Le CHECK garantit qu'aucun statut inconnu ne peut être enregistré, même hors application
    status                  VARCHAR(20)  NOT NULL
        CONSTRAINT ck_purchase_orders_status
            CHECK (status IN ('DRAFT', 'VALIDATED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED')),
    created_at              TIMESTAMPTZ  NOT NULL DEFAULT now(),
    -- Auteur du bon. Facultatif : ON DELETE SET NULL garde le bon si le compte est supprimé
    created_by              BIGINT
        CONSTRAINT fk_purchase_orders_created_by REFERENCES users (id) ON DELETE SET NULL,
    -- Renseignés à la validation uniquement (null tant que le bon est un brouillon)
    validated_at            TIMESTAMPTZ,
    -- Date de validation + délai du fournisseur : sert à repérer les livraisons en retard
    expected_delivery_date  DATE,
    -- Tout bon sorti du brouillon a été validé : ses dates de validation et de livraison prévue
    -- sont donc connues (elles sont conservées après une annulation ou une réception)
    CONSTRAINT ck_purchase_orders_validation_dates
        CHECK (status = 'DRAFT' OR (validated_at IS NOT NULL AND expected_delivery_date IS NOT NULL))
);

-- Bons d'un fournisseur (brouillon existant, refus de suppression d'un fournisseur)
CREATE INDEX idx_purchase_orders_supplier_id ON purchase_orders (supplier_id);
-- Filtre de la liste par statut et recherche des bons en attente de livraison
CREATE INDEX idx_purchase_orders_status ON purchase_orders (status);

CREATE TABLE purchase_order_lines (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Une ligne n'existe pas sans son bon : supprimer un brouillon supprime ses lignes
    purchase_order_id   BIGINT        NOT NULL
        CONSTRAINT fk_purchase_order_lines_order REFERENCES purchase_orders (id) ON DELETE CASCADE,
    -- Pas de cascade côté produit : un produit commandé ne peut pas être supprimé
    product_id          BIGINT        NOT NULL
        CONSTRAINT fk_purchase_order_lines_product REFERENCES products (id),
    quantity_ordered    INTEGER       NOT NULL
        CONSTRAINT ck_purchase_order_lines_quantity_ordered CHECK (quantity_ordered > 0),
    -- Quantité déjà livrée (réception, étape 6) : jamais plus que la quantité commandée
    quantity_received   INTEGER       NOT NULL DEFAULT 0
        CONSTRAINT ck_purchase_order_lines_quantity_received
            CHECK (quantity_received >= 0 AND quantity_received <= quantity_ordered),
    -- Prix FIGÉ au moment de l'ajout : un changement de prix du catalogue ne modifie pas un bon existant
    unit_price          NUMERIC(10, 2) NOT NULL
        CONSTRAINT ck_purchase_order_lines_unit_price CHECK (unit_price >= 0),
    -- Explication chiffrée d'une ligne proposée automatiquement ; null pour une ligne saisie à la main
    justification       VARCHAR(500),
    -- Un produit apparaît au plus une fois par bon : on modifie la quantité de sa ligne
    -- (cette contrainte sert aussi d'index sur purchase_order_id, colonne en tête)
    CONSTRAINT uq_purchase_order_lines_order_product UNIQUE (purchase_order_id, product_id)
);

-- Quantités déjà en commande par produit, et refus de suppression d'un produit commandé
CREATE INDEX idx_purchase_order_lines_product_id ON purchase_order_lines (product_id);
