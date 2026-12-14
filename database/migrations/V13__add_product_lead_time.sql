-- Étape 17 : un délai de livraison par produit.
-- Jusqu'ici, le délai n'existait que sur le fournisseur : tous ses produits partageaient le même. Or un même
-- fournisseur livre certains articles depuis son stock et en fait venir d'autres (ex. un composant importé).
-- Comme dans un ERP, chaque produit porte désormais son propre délai, SEULE valeur utilisée par les calculs
-- (prévision des ruptures, quantité proposée, livraison prévue d'un bon).

-- 1. Colonne ajoutée sans contrainte, le temps de la remplir.
ALTER TABLE products
    ADD COLUMN lead_time_days INT;

-- 2. Chaque produit existant reçoit le délai de son fournisseur : sur une base déjà en service,
-- les prévisions et les propositions restent exactement les mêmes après la migration.
UPDATE products p
SET lead_time_days = s.lead_time_days
FROM suppliers s
WHERE s.id = p.supplier_id;

-- 3. Obligatoire et borné comme celui du fournisseur (V2).
-- Pas de DEFAULT : le délai est toujours fourni explicitement (formulaire produit, données de démonstration),
-- pour qu'une valeur par défaut ne devienne pas une seconde source de vérité silencieuse.
ALTER TABLE products
    ALTER COLUMN lead_time_days SET NOT NULL,
    ADD CONSTRAINT ck_products_lead_time_days CHECK (lead_time_days BETWEEN 0 AND 365);

-- 4. Le délai du fournisseur est conservé, mais il change de rôle.
COMMENT ON COLUMN suppliers.lead_time_days IS
    'Délai habituel du fournisseur, en jours : valeur proposée à la création d''un produit, jamais utilisée dans un calcul';
COMMENT ON COLUMN products.lead_time_days IS
    'Délai de livraison du produit, en jours : seule valeur utilisée par les prévisions et les bons de commande';
