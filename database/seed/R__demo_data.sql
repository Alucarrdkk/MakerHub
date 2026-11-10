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

-- ---------------------------------------------------------------------------------------------
-- Historique de mouvements de stock (étape 3) sur les 60 derniers jours.
--
-- Principe : on part du stock ACTUEL de chaque produit (déjà posé ci-dessus) et on reconstruit
-- un passé cohérent avec lui :
--   1. des sorties (OUT) régulières, calculées à partir d'une petite table de paramètres ;
--   2. éventuellement une « Réception fournisseur » (IN) intermédiaire, pour le réalisme ;
--   3. un « Inventaire initial » (IN) il y a 60 jours, dont la quantité est DÉDUITE :
--        inventaire initial = stock actuel + total des sorties − réception
--      ainsi (somme des IN) − (somme des OUT) = stock actuel, exactement.
-- stock_after est ensuite calculé par une somme cumulée (fonction de fenêtre), dans l'ordre chronologique.
--
-- Les dates sont relatives à now() : la démo reste « fraîche » quel que soit le jour où la base est créée.
-- Aucune fonction random() : le résultat est reproductible et vérifiable.
--
-- Idempotence : seuls les produits du seed qui n'ont encore AUCUN mouvement reçoivent l'historique.
-- Un rejeu du script n'ajoute donc rien, et un produit créé par l'utilisateur n'est jamais touché.
--
-- Jours sans mouvement : 7 et 30. Ce sont les bornes des fenêtres « 7 derniers jours » et
-- « 30 derniers jours » : sans mouvement ces jours-là, les calculs de consommation donnent le même
-- résultat quelle que soit l'heure d'exécution (et que le backend compte en dates ou en horodatages).
-- Les mouvements ont lieu entre 8 h et 18 h, heure de Bruxelles : un mouvement du jour J-29 est donc
-- toujours à moins de 30 jours de now(), un mouvement du jour J-31 toujours à plus de 30 jours
-- (même raisonnement pour J-6 / J-8 avec la fenêtre de 7 jours).
-- ---------------------------------------------------------------------------------------------
INSERT INTO stock_movements (product_id, type, quantity, stock_after, reason, created_by, created_at)
WITH params (sku, out_qty, out_every, recent_qty, recent_every, outs_from_day, reception_day, reception_qty) AS (
    -- out_qty / out_every       : une sortie de out_qty unités tous les out_every jours (jours 8 à 59)
    -- recent_qty / recent_every : même chose sur les 6 derniers jours (permet une hausse récente)
    -- outs_from_day             : aucune sortie plus récente que ce jour (1 = sorties jusqu'à hier)
    -- reception_day / _qty      : réception fournisseur intermédiaire (facultative)
    VALUES
    -- Consommation régulière, stock confortable (rupture lointaine)
    ('FIL-PLA-BLK',  1,    3,    1,    3,    1,  35,   8),
    ('VIS-M3-10',    25,   1,    25,   1,    1,  40,   500),
    ('ECR-M3',       15,   1,    15,   1,    1,  45,   300),
    ('INS-M3',       10,   2,    10,   2,    1,  NULL, NULL),
    ('ELE-LED-R5',   10,   3,    10,   3,    1,  NULL, NULL),
    ('CON-PEI-235',  1,    15,   NULL, NULL, 1,  NULL, NULL),
    ('CON-MDF-3MM',  2,    2,    2,    2,    1,  28,   20),
    -- Rupture estimée dans les prochains jours (ESP32 : avant le délai de 10 jours du fournisseur)
    ('FIL-PLA-WHT',  1,    2,    1,    2,    1,  NULL, NULL),
    ('ELE-ESP32',    1,    2,    1,    2,    1,  25,   10),
    ('CON-IPA-1L',   1,    3,    1,    3,    1,  33,   6),
    -- Situation inhabituelle : forte hausse des sorties sur les derniers jours
    ('FIL-PETG-CLR', 1,    5,    1,    1,    1,  NULL, NULL),
    ('VIS-M4-16',    10,   2,    20,   1,    1,  NULL, NULL),
    -- En rupture (stock 0) : sorties récentes qui ont vidé le stock
    ('FIL-TPU-RED',  1,    3,    1,    2,    1,  20,   4),
    -- Aucune sortie sur 30 jours : quelques sorties anciennes (NEMA 17) ou aucune (résistances)
    ('ELE-NEMA17',   1,    10,   NULL, NULL, 31, NULL, NULL),
    ('ELE-RES-220',  NULL, NULL, NULL, NULL, 1,  NULL, NULL)
),
-- Produits du seed qui n'ont encore aucun mouvement (condition d'idempotence)
targets AS (
    SELECT pr.*, p.id AS product_id, p.current_stock
    FROM params pr
    JOIN products p ON lower(p.sku) = lower(pr.sku)
    WHERE NOT EXISTS (SELECT 1 FROM stock_movements m WHERE m.product_id = p.id)
),
-- Sorties : un jour d (1 = hier ... 59) produit une sortie s'il tombe sur la fréquence du produit
outs AS (
    SELECT t.product_id, t.sku, d AS day_offset,
           CASE WHEN d <= 6 THEN t.recent_qty ELSE t.out_qty END AS qty
    FROM targets t
    CROSS JOIN generate_series(1, 59) AS d
    WHERE d NOT IN (7, 30)
      AND d >= t.outs_from_day
      AND (   (d <= 6 AND d % t.recent_every = 0)
           OR (d >  6 AND d % t.out_every    = 0))
),
-- Réception intermédiaire. LEAST() garantit que le stock juste avant la réception reste >= 0
-- (stock avant réception = stock actuel + sorties postérieures − réception), même si le stock
-- actuel a été modifié depuis le seed.
receptions AS (
    SELECT t.product_id, t.reception_day AS day_offset,
           LEAST(t.reception_qty,
                 t.current_stock + COALESCE((SELECT sum(o.qty) FROM outs o
                                             WHERE o.product_id = t.product_id
                                               AND o.day_offset < t.reception_day), 0)) AS qty
    FROM targets t
    WHERE t.reception_day IS NOT NULL
),
-- Inventaire initial déduit : tout ce qui est sorti, plus le stock actuel, moins ce qui est entré depuis
initial AS (
    SELECT t.product_id, 60 AS day_offset,
           t.current_stock
             + COALESCE((SELECT sum(o.qty) FROM outs o WHERE o.product_id = t.product_id), 0)
             - COALESCE((SELECT sum(r.qty) FROM receptions r WHERE r.product_id = t.product_id), 0) AS qty
    FROM targets t
),
-- Minuit aujourd'hui, en heure LOCALE de Bruxelles (timestamp sans fuseau). Les heures de la démo
-- sont pensées en heure de l'atelier : sans cette conversion, elles seraient calculées dans le fuseau
-- de la session (UTC dans le conteneur) et s'afficheraient décalées d'1 h (hiver) ou 2 h (été).
local_today AS (
    SELECT date_trunc('day', now() AT TIME ZONE 'Europe/Brussels') AS midnight
),
-- Tous les mouvements, avec leur heure locale : inventaire à 8 h, réception à 8 h 30,
-- sorties entre 10 h et 17 h 59 (heure et minute dérivées du jour et de la référence, donc fixes).
-- Le calcul se fait en heure locale (jours de calendrier), ce qui reste juste au passage heure d'été / d'hiver.
movements AS (
    SELECT product_id, 'IN' AS type, qty, 'Inventaire initial' AS reason,
           lt.midnight - make_interval(days => day_offset) + interval '8 hours' AS local_at
    FROM initial CROSS JOIN local_today lt
    UNION ALL
    SELECT product_id, 'IN', qty, 'Réception fournisseur',
           lt.midnight - make_interval(days => day_offset) + interval '8 hours 30 minutes'
    FROM receptions CROSS JOIN local_today lt
    UNION ALL
    SELECT product_id, 'OUT', qty,
           (ARRAY['Atelier', 'Projet client', 'Maintenance', 'Prototype', 'Formation'])[1 + (day_offset + length(sku)) % 5],
           lt.midnight - make_interval(days => day_offset)
             + make_interval(hours => 10 + (day_offset * 3 + length(sku)) % 8,
                             mins  => (day_offset * 13 + length(sku) * 7) % 60)
    FROM outs CROSS JOIN local_today lt
)
SELECT m.product_id, m.type, m.qty,
       -- Stock après le mouvement = cumul chronologique des entrées (+) et sorties (−)
       sum(CASE WHEN m.type = 'IN' THEN m.qty ELSE -m.qty END)
           OVER (PARTITION BY m.product_id ORDER BY m.local_at),
       m.reason,
       (SELECT u.id FROM users u WHERE u.username = 'magasinier'),
       -- Heure locale de Bruxelles reconvertie en instant absolu (TIMESTAMPTZ) pour le stockage
       m.local_at AT TIME ZONE 'Europe/Brussels'
FROM movements m
-- Une quantité nulle (ex. produit sans stock ni sortie) ne donne pas de mouvement : CHECK quantity > 0
WHERE m.qty > 0
ORDER BY m.local_at, m.product_id;

-- ---------------------------------------------------------------------------------------------
-- Bons de commande de démonstration (étape 5) : deux bons VALIDÉS, en attente de livraison.
--   - ElectroComposants : validé il y a 12 jours, livraison prévue il y a 2 jours → EN RETARD ;
--   - Visserie Express  : validé hier, livraison prévue demain → en cours.
-- Leurs quantités comptent comme « déjà en commande » dans les propositions automatiques.
-- Ils ne créent aucun mouvement de stock : le stock ne change qu'à la réception (étape 6).
--
-- Idempotence : les bons ne sont insérés que si la table est encore vide (premier lancement).
-- Dates relatives à now(), et « aujourd'hui » pris en heure de Bruxelles, comme l'historique ci-dessus.
-- ---------------------------------------------------------------------------------------------
WITH demo_orders (supplier_name, sku, quantity, validated_days_ago, delivery_in_days) AS (
    VALUES
    ('ElectroComposants', 'ELE-ESP32', 10, 12, -2),
    ('Visserie Express',  'VIS-M4-16', 200, 1, 1)
),
inserted_orders AS (
    INSERT INTO purchase_orders (reference, supplier_id, status, created_at, created_by,
                                 validated_at, expected_delivery_date)
    SELECT
        -- Référence au format BC-AAAA-NNNN, numérotée par la même séquence que l'application
        'BC-' || to_char(now() AT TIME ZONE 'Europe/Brussels', 'YYYY') || '-'
            || lpad(nextval('purchase_order_reference_seq')::text, 4, '0'),
        s.id,
        'VALIDATED',
        -- Brouillon créé une heure avant sa validation
        now() - make_interval(days => d.validated_days_ago) - interval '1 hour',
        (SELECT u.id FROM users u WHERE u.username = 'magasinier'),
        now() - make_interval(days => d.validated_days_ago),
        (now() AT TIME ZONE 'Europe/Brussels')::date + d.delivery_in_days
    FROM demo_orders d
    JOIN suppliers s ON s.name = d.supplier_name
    WHERE NOT EXISTS (SELECT 1 FROM purchase_orders)
    -- Le plus ancien reçoit le premier numéro (PostgreSQL trie avant d'appeler nextval)
    ORDER BY d.validated_days_ago DESC
    RETURNING id, supplier_id
)
-- Une ligne par bon, au prix actuel du produit ; pas de justification (bons « saisis à la main »)
INSERT INTO purchase_order_lines (purchase_order_id, product_id, quantity_ordered, unit_price)
SELECT o.id, p.id, d.quantity, p.unit_price
FROM inserted_orders o
JOIN suppliers s ON s.id = o.supplier_id
JOIN demo_orders d ON d.supplier_name = s.name
JOIN products p ON lower(p.sku) = lower(d.sku);
