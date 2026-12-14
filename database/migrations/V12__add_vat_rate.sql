-- Étape 16 : un taux de TVA par produit.
-- Jusqu'ici, le PDF des bons appliquait un taux unique de 21 % au total du bon. Or un atelier achète aussi des
-- produits à taux réduit (ex. livres, certains équipements) : chaque produit porte désormais son propre taux.
-- Taux belges en vigueur, en pourcentage entier : 21 (normal), 12 (intermédiaire), 6 (réduit), 0 (exonéré).
-- La TVA reste « indicative » : seul le PDF l'affiche, c'est la facture du fournisseur qui fait foi ; le seuil
-- d'approbation et les totaux de l'application restent hors TVA.

-- 1. Taux du produit, modifiable depuis le catalogue.
-- DEFAULT 21 : les produits existants (et les données de démonstration, insérées sans cette colonne)
-- reçoivent le taux normal, celui qu'appliquait le PDF jusqu'ici : aucun bon existant ne change de montant.
ALTER TABLE products
    ADD COLUMN vat_rate SMALLINT NOT NULL DEFAULT 21
        CONSTRAINT ck_products_vat_rate CHECK (vat_rate IN (0, 6, 12, 21));

-- 2. Taux de la ligne de bon : une COPIE figée du taux du produit au moment où la ligne est créée, comme
-- unit_price (V4). Changer le taux d'un produit ne modifie donc pas les bons déjà établis.
-- DEFAULT 21 : même raison que ci-dessus pour les lignes existantes et la démonstration.
ALTER TABLE purchase_order_lines
    ADD COLUMN vat_rate SMALLINT NOT NULL DEFAULT 21
        CONSTRAINT ck_purchase_order_lines_vat_rate CHECK (vat_rate IN (0, 6, 12, 21));
