-- Étape 7 : notifications affichées dans l'application (cloche du menu, tableau de bord).
-- Les notifications sont COMMUNES à tous les utilisateurs : il n'y a pas de notification par personne
-- (pas de colonne user_id). L'atelier n'a qu'un stock : une alerte lue par le magasinier ou par le
-- responsable est considérée comme traitée pour toute l'équipe.

CREATE TABLE notifications (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- THRESHOLD_REACHED : une sortie a fait passer le stock au seuil minimum (ou en dessous)
    -- STOCKOUT_FORECAST : rupture prévue avant la livraison la plus rapide possible, ou stock déjà à 0
    -- LATE_DELIVERY     : bon de commande attendu dont la date de livraison prévue est dépassée
    type               VARCHAR(30)  NOT NULL
        CONSTRAINT ck_notifications_type
            CHECK (type IN ('THRESHOLD_REACHED', 'STOCKOUT_FORECAST', 'LATE_DELIVERY')),
    -- Texte prêt à afficher, construit par le backend au moment de la création (en français)
    message            VARCHAR(300) NOT NULL,
    -- Élément concerné : un produit (seuil, rupture) OU un bon de commande (retard), l'autre reste null.
    -- ON DELETE CASCADE : une alerte n'a plus de sens sans son objet, elle disparaît avec lui
    -- (et ne bloque donc jamais la suppression d'un produit ou d'un brouillon)
    product_id         BIGINT
        CONSTRAINT fk_notifications_product REFERENCES products (id) ON DELETE CASCADE,
    purchase_order_id  BIGINT
        CONSTRAINT fk_notifications_purchase_order REFERENCES purchase_orders (id) ON DELETE CASCADE,
    is_read            BOOLEAN      NOT NULL DEFAULT false,
    created_at         TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Liste « non lues d'abord filtrées, plus récentes en premier » et compteur de non lues (cloche)
CREATE INDEX idx_notifications_is_read_created_at ON notifications (is_read, created_at DESC);
-- Recherche d'une notification non lue existante pour un produit ou un bon (anti-doublon),
-- et suppression en cascade sans parcourir toute la table
CREATE INDEX idx_notifications_product_id ON notifications (product_id);
CREATE INDEX idx_notifications_purchase_order_id ON notifications (purchase_order_id);
