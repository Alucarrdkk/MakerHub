-- Étape 3 : mouvements de stock (entrées et sorties).
-- Règle métier : products.current_stock n'est modifié QUE par la création d'un mouvement.
-- Cette table est donc l'historique complet qui explique le stock actuel de chaque produit.

CREATE TABLE stock_movements (
    id           BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Produit concerné. Pas de ON DELETE CASCADE : l'historique ne doit jamais disparaître
    -- silencieusement ; un produit qui a des mouvements ne peut donc pas être supprimé
    product_id   BIGINT       NOT NULL
        CONSTRAINT fk_stock_movements_product REFERENCES products (id),
    -- Sens du mouvement : IN = entrée (réception, inventaire), OUT = sortie (consommation)
    type         VARCHAR(10)  NOT NULL
        CONSTRAINT ck_stock_movements_type CHECK (type IN ('IN', 'OUT')),
    -- Quantité toujours positive : c'est le type qui donne le sens (+ ou -)
    quantity     INTEGER      NOT NULL
        CONSTRAINT ck_stock_movements_quantity CHECK (quantity > 0),
    -- Stock du produit juste après ce mouvement : permet de relire l'évolution du stock
    -- sans recalculer, et de vérifier la cohérence de l'historique (traçabilité)
    stock_after  INTEGER      NOT NULL
        CONSTRAINT ck_stock_movements_stock_after CHECK (stock_after >= 0),
    -- Motif libre et facultatif (« Atelier », « Réception fournisseur »...)
    reason       VARCHAR(200),
    -- Auteur du mouvement. Facultatif : null pour les données système, et ON DELETE SET NULL
    -- pour garder le mouvement si le compte de l'utilisateur est supprimé
    created_by   BIGINT
        CONSTRAINT fk_stock_movements_created_by REFERENCES users (id) ON DELETE SET NULL,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT now()
);

-- Historique d'un produit (du plus récent au plus ancien) et calculs de consommation
-- (« sorties des 30 derniers jours de ce produit ») : l'index couvre le filtre et le tri.
-- Il sert aussi d'index sur la clé étrangère product_id (colonne en tête).
CREATE INDEX idx_stock_movements_product_created_at ON stock_movements (product_id, created_at DESC);

-- Historique global de tous les mouvements, du plus récent au plus ancien
CREATE INDEX idx_stock_movements_created_at ON stock_movements (created_at DESC);

-- Note : pas d'index sur created_by, on ne filtre pas les mouvements par auteur.
-- La suppression d'un utilisateur parcourt la table (ON DELETE SET NULL), opération rare et acceptable.
