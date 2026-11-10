-- Données de démonstration (migration Flyway répétable : rejouée à chaque modification du fichier).
-- Le script doit donc être idempotent : ON CONFLICT DO NOTHING évite les doublons
-- et ne réécrit pas une ligne déjà présente.

-- Comptes de démo. gen_salt('bf', 10) produit un hash BCrypt de coût 10,
-- le même format que BCryptPasswordEncoder côté Spring.
INSERT INTO users (username, password_hash, full_name, role)
VALUES
    ('magasinier',  crypt('magasinier123',  gen_salt('bf', 10)), 'Marc Magasinier',  'MAGASINIER'),
    ('responsable', crypt('responsable123', gen_salt('bf', 10)), 'Rita Responsable', 'RESPONSABLE')
ON CONFLICT (username) DO NOTHING;

-- Fournisseurs : des délais de livraison différents (2 à 10 jours) pour que les prévisions
-- de rupture et les propositions de commande donnent des résultats variés.
INSERT INTO suppliers (name, email, phone, lead_time_days)
VALUES
    ('Visserie Express',    'commandes@visserie-express.be', '+32 2 345 67 89', 2),
    ('Filaments Benelux',   'ventes@filaments-benelux.be',   '+32 4 221 33 10', 4),
    ('Atelier Fournitures', 'contact@atelier-fournitures.be', NULL,             6),
    ('ElectroComposants',   'orders@electrocomposants.eu',   '+33 3 88 12 45 60', 10)
-- La cible du conflit doit reprendre l'expression de l'index unique (lower(name)), entre doubles parenthèses
ON CONFLICT ((lower(name))) DO NOTHING;

-- Produits de l'atelier. Le fournisseur est retrouvé par son nom (sous-requête) plutôt que par un id
-- en dur, car les id générés peuvent différer d'une base à l'autre.
-- Cas parlants pour les écrans suivants : PLA blanc, vis M4 et ESP32 sous le seuil,
-- alcool isopropylique exactement au seuil, TPU rouge en rupture (stock 0).
INSERT INTO products (sku, name, unit, current_stock, min_threshold, pack_size, unit_price, supplier_id)
SELECT p.sku, p.name, p.unit, p.current_stock, p.min_threshold, p.pack_size, p.unit_price,
       (SELECT s.id FROM suppliers s WHERE s.name = p.supplier_name)
FROM (VALUES
    ('FIL-PLA-BLK',  'Filament PLA noir 1,75 mm (1 kg)',       'bobine', 12,  5,   4,   22.90, 'Filaments Benelux'),
    ('FIL-PLA-WHT',  'Filament PLA blanc 1,75 mm (1 kg)',      'bobine', 3,   5,   4,   22.90, 'Filaments Benelux'),
    ('FIL-PETG-CLR', 'Filament PETG transparent 1,75 mm (1 kg)', 'bobine', 6, 3,   2,   27.50, 'Filaments Benelux'),
    ('FIL-TPU-RED',  'Filament TPU flexible rouge 1,75 mm (500 g)', 'bobine', 0, 2, 2,  34.00, 'Filaments Benelux'),
    ('VIS-M3-10',    'Vis CHC M3 x 10 mm inox',                'pièce',  850, 200, 100, 0.08,  'Visserie Express'),
    ('VIS-M4-16',    'Vis CHC M4 x 16 mm inox',                'pièce',  150, 200, 100, 0.11,  'Visserie Express'),
    ('ECR-M3',       'Écrou hexagonal M3 inox',                'pièce',  600, 200, 100, 0.04,  'Visserie Express'),
    ('INS-M3',       'Insert fileté laiton M3 (à chaud)',      'pièce',  300, 100, 50,  0.15,  'Visserie Express'),
    ('ELE-ESP32',    'Carte de développement ESP32',           'pièce',  4,   10,  5,   7.90,  'ElectroComposants'),
    ('ELE-NEMA17',   'Moteur pas-à-pas NEMA 17',               'pièce',  6,   4,   2,   14.50, 'ElectroComposants'),
    ('ELE-LED-R5',   'LED rouge 5 mm',                         'pièce',  420, 100, 100, 0.06,  'ElectroComposants'),
    ('ELE-RES-220',  'Résistance 220 ohms 1/4 W',              'pièce',  500, 200, 100, 0.02,  'ElectroComposants'),
    ('CON-IPA-1L',   'Alcool isopropylique 99 % (1 L)',        'litre',  3,   3,   6,   9.80,  'Atelier Fournitures'),
    ('CON-PEI-235',  'Plateau d''impression PEI texturé 235 mm', 'pièce', 2,  1,   1,   29.00, 'Atelier Fournitures'),
    ('CON-MDF-3MM', 'Panneau MDF 3 mm pour découpe laser (60 x 40 cm)', 'pièce', 40, 15, 10, 2.35, 'Atelier Fournitures')
) AS p (sku, name, unit, current_stock, min_threshold, pack_size, unit_price, supplier_name)
ON CONFLICT ((lower(sku))) DO NOTHING;
