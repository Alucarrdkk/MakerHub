-- Étape 2 : fournisseurs et produits (catalogue de l'atelier).

CREATE TABLE suppliers (
    id              BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Nom unique sans tenir compte de la casse (index uq_suppliers_name plus bas) : c'est ainsi que
    -- le magasinier identifie un fournisseur (et que le seed le retrouve)
    name            VARCHAR(100) NOT NULL,
    -- Coordonnées facultatives : on peut enregistrer un fournisseur avant de connaître son contact
    email           VARCHAR(150),
    phone           VARCHAR(30),
    -- Délai de livraison en jours : sert à anticiper les ruptures et à calculer les quantités à commander
    -- Bornes identiques à la validation de l'API (0 à 365 jours)
    lead_time_days  INT          NOT NULL CHECK (lead_time_days BETWEEN 0 AND 365)
);

-- Index unique sur lower(name) plutôt qu'une contrainte UNIQUE simple : « Visserie Express » et
-- « visserie express » désignent le même fournisseur et ne doivent pas pouvoir coexister
CREATE UNIQUE INDEX uq_suppliers_name ON suppliers (lower(name));

CREATE TABLE products (
    id             BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Référence interne (Stock Keeping Unit), unique sans tenir compte de la casse (index uq_products_sku) :
    -- c'est elle qu'on cherche et qu'on imprime sur les bons
    sku            VARCHAR(30)   NOT NULL,
    name           VARCHAR(150)  NOT NULL,
    -- Unité dans laquelle le stock est compté (« pièce », « kg », « bobine »...)
    unit           VARCHAR(20)   NOT NULL,
    -- Stock actuel : modifié uniquement par les mouvements de stock (étape 3), jamais négatif
    current_stock  INT           NOT NULL DEFAULT 0 CHECK (current_stock >= 0),
    -- Seuil minimum : à ce niveau ou en dessous, le produit doit être réapprovisionné
    min_threshold  INT           NOT NULL CHECK (min_threshold >= 0),
    -- Conditionnement : quantité par colis commandé ; les commandes sont arrondies à un multiple
    pack_size      INT           NOT NULL CHECK (pack_size >= 1),
    -- Prix unitaire d'achat en euros ; NUMERIC évite les erreurs d'arrondi des nombres à virgule flottante
    unit_price     NUMERIC(10, 2) NOT NULL CHECK (unit_price >= 0),
    -- Chaque produit est commandé chez un seul fournisseur.
    -- Pas de ON DELETE CASCADE : supprimer un fournisseur ne doit jamais effacer des produits
    supplier_id    BIGINT        NOT NULL REFERENCES suppliers (id)
);

-- Même principe que pour les fournisseurs : « FIL-PLA-BLK » et « fil-pla-blk » sont la même référence
CREATE UNIQUE INDEX uq_products_sku ON products (lower(sku));

-- PostgreSQL n'indexe pas automatiquement les clés étrangères : cet index accélère
-- « produits d'un fournisseur » et la vérification faite avant de supprimer un fournisseur
CREATE INDEX idx_products_supplier_id ON products (supplier_id);
