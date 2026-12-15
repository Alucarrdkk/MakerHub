-- =================================================================================================
-- Données de démonstration de MakerHub
-- (migration Flyway RÉPÉTABLE : Flyway la rejoue chaque fois que le contenu de ce fichier change)
--
-- Contenu :
--   1. les deux comptes de démo (toujours insérés, sans doublon) ;
--   2. un atelier complet, chargé UNIQUEMENT dans une base vide (aucun produit) :
--      la fiche de l'entreprise fictive « Imprim3D » (table company_profile, V11),
--      5 fournisseurs, 26 produits, et près de trois ans d'historique (mouvements de stock,
--      bons de commande, réceptions, régularisations d'inventaire), daté par rapport au jour
--      de création de la base.
--
-- Une base déjà utilisée n'est JAMAIS modifiée par ce script (au-delà des comptes de démo).
-- Pour recevoir ce jeu de données, une base existante doit être recréée :
--     docker compose down -v   puis   docker compose up
--
-- -------------------------------------------------------------------------------------------------
-- PRINCIPE DE LA SIMULATION : « on remonte le temps »
--
-- On connaît la fin de l'histoire (le stock actuel de chaque produit, choisi pour la démo) et on
-- reconstitue un passé qui y mène exactement :
--
--   a) Les SORTIES sont calculées d'avance, jour ouvré par jour ouvré, depuis le 1er janvier de
--      l'année N-2 : consommation habituelle du produit × saison (creux en août, fermeture entre
--      Noël et Nouvel An) × croissance de l'atelier (−12 % par année passée) × un « aléa ».
--      Les 30 derniers jours suivent au contraire un profil fixe, conçu pour la démonstration
--      (rupture, produit critique, hausses inhabituelles...).
--
--   b) On part du stock actuel et on recule jour par jour jusqu'à l'arrivée du produit :
--        - reculer d'un jour « rend » les sorties de ce jour (la veille, le stock était plus haut) ;
--        - un jour de livraison possible du fournisseur, si le stock reconstitué est assez haut pour
--          contenir une commande (quantité commandée + « point bas »), c'est qu'une livraison est
--          arrivée ce jour-là : on enregistre une réception (le stock d'avant redescend au point bas,
--          proche du seuil minimum : c'est le moment où le magasinier avait recommandé) ;
--        - ce qui reste au premier jour est l'« Inventaire initial ».
--      Résultat GARANTI par construction : (entrées − sorties) = stock actuel, et le stock ne passe
--      jamais sous zéro (on ne retire une réception que si le stock d'avant reste au point bas).
--
--   c) Chaque réception devient une ligne de bon de commande. Les commandes partent les jours de
--      commande du fournisseur (ex. lundi et jeudi) et arrivent après son délai, parfois en retard :
--      les produits d'un même fournisseur commandés le même jour sont donc regroupés dans un même bon.
--      Quelques bons anciens sont livrés en deux fois, soldés (CLOSED) ou annulés (CANCELLED).
--
--   d) Les deux bons ouverts de la démo (ESP32 en retard, vis M4 en cours) sont ajoutés tels quels,
--      ainsi qu'un bon « à approuver » (Matériaux Laser Wallonie, au-delà du seuil d'approbation de
--      500 €) et la notification qui le signale au responsable.
--
-- Aucune fonction random() : un « aléa » déterministe est tiré de l'empreinte md5 d'un texte
-- (référence du produit + jour...). Deux bases créées le même jour sont donc identiques.
--
-- Fenêtres de calcul des prévisions : aucun mouvement les jours J-7 et J-30 (bornes des fenêtres
-- « 7 derniers jours » et « 30 derniers jours ») ni aujourd'hui. Les mouvements ont lieu entre 8 h
-- et 17 h 30, heure de Bruxelles : un mouvement du jour J-29 est donc toujours à moins de 30 jours
-- de l'instant présent, un mouvement du jour J-31 toujours à plus de 30 jours (idem pour J-6 / J-8).
-- =================================================================================================


-- 1. Comptes de démo. gen_salt('bf', 10) produit un hash BCrypt de coût 10,
--    le même format que BCryptPasswordEncoder côté Spring. ON CONFLICT : rien n'est réécrit au rejeu.
INSERT INTO users (username, password_hash, full_name, role)
VALUES
    ('magasinier',  crypt('magasinier123',  gen_salt('bf', 10)), 'Marc Magasinier',  'MAGASINIER'),
    ('responsable', crypt('responsable123', gen_salt('bf', 10)), 'Rita Responsable', 'RESPONSABLE')
ON CONFLICT (username) DO NOTHING;


-- « Aléa » déterministe : un nombre entre 0 (inclus) et 1 (exclu) tiré de l'empreinte md5 d'un texte.
-- Même texte → même nombre, à chaque exécution. Fonction temporaire (schéma pg_temp), supprimée en fin de script.
CREATE OR REPLACE FUNCTION pg_temp.demo_alea(cle text) RETURNS numeric
    LANGUAGE sql IMMUTABLE
AS $alea$
    SELECT ('x' || substr(md5(cle), 1, 8))::bit(32)::bigint / 4294967296.0
$alea$;


DO $demo$
DECLARE
    v_today        date;     -- aujourd'hui, à Bruxelles
    v_start        date;     -- 1er janvier de l'année N-2 : début de l'historique
    v_year_n       int;      -- année en cours
    v_magasinier   bigint;
    v_responsable  bigint;
    -- Reconstitution à rebours d'un produit
    v_product      record;
    v_outs         int[];    -- sorties de chaque jour (indice 1 = premier jour de l'historique)
    v_slots        date[];   -- jour de commande dont la livraison arrive ce jour-là (NULL sinon)
    v_regs         int[];    -- régularisation d'inventaire du jour (+ entrée, − sortie, 0 aucune)
    v_stock        int;      -- stock reconstitué à l'instant considéré
    v_day          date;
    v_qty          int;
    v_low          int;
    v_delta        int;
    -- Numérotation des bons
    v_first_number bigint;
    v_order_count  int;
    v_errors       int;
    v_pending_total numeric;  -- montant du bon de démo à approuver (contrôle final)
BEGIN
    -- Idempotence : le jeu de démonstration n'est chargé que dans une base sans aucun produit.
    -- Un rejeu (ou une base déjà utilisée) ne duplique donc rien et ne touche à aucune donnée.
    IF EXISTS (SELECT 1 FROM products) THEN
        RAISE NOTICE 'Données de démonstration non chargées : la base contient déjà des produits.';
        RETURN;
    END IF;

    -- « Aujourd'hui » en heure de Bruxelles : la démo reste « fraîche » quel que soit le jour de création
    v_today  := (now() AT TIME ZONE 'Europe/Brussels')::date;
    v_year_n := extract(year FROM v_today)::int;
    v_start  := make_date(v_year_n - 2, 1, 1);
    SELECT id INTO v_magasinier  FROM users WHERE username = 'magasinier';
    SELECT id INTO v_responsable FROM users WHERE username = 'responsable';

    -- ---------------------------------------------------------------------------------------------
    -- Fiche de l'entreprise (ligne unique créée par V11 avec le nom provisoire « Mon entreprise »).
    --    Coordonnées FICTIVES : domaine .example (réservé, aucun e-mail ne peut partir), TVA et téléphone
    --    inventés. updated_at / updated_by restent NULL : la fiche n'a encore été modifiée par personne.
    -- ---------------------------------------------------------------------------------------------
    UPDATE company_profile
    SET name         = 'Imprim3D',
        address_line = 'Rue de l''Atelier 12',
        postal_code  = '1000',
        city         = 'Bruxelles',
        country      = 'Belgique',
        vat_number   = 'BE 0123.456.789',
        email        = 'magasin@imprim3d.example',
        phone        = '+32 2 123 45 67'
    WHERE id = 1;

    -- ---------------------------------------------------------------------------------------------
    -- 2. Fournisseurs. Délais variés (2 à 10 jours) pour des prévisions et propositions variées.
    --    order_weekdays : jours où le magasinier passe commande (1 = lundi ... 5 = vendredi), choisis
    --    pour que la livraison tombe un jour ouvré (ex. lundi + 10 jours = jeudi de la semaine suivante).
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_suppliers (name, email, phone, lead_time_days, order_weekdays) ON COMMIT DROP AS
    VALUES
        ('Visserie Express',         'commandes@visserie-express.be',  '+32 2 345 67 89',   2,  ARRAY[1, 3]),
        ('Filaments Benelux',        'ventes@filaments-benelux.be',    '+32 4 221 33 10',   4,  ARRAY[1, 4]),
        ('Atelier Fournitures',      'contact@atelier-fournitures.be', NULL,                6,  ARRAY[2]),
        ('ElectroComposants',        'orders@electrocomposants.eu',    '+33 3 88 12 45 60', 10, ARRAY[1]),
        ('Matériaux Laser Wallonie', 'commandes@materiaux-laser.be',   '+32 81 24 56 70',   5,  ARRAY[3]);

    INSERT INTO suppliers (name, email, phone, lead_time_days)
    SELECT name, email, phone, lead_time_days FROM demo_suppliers
    -- La cible du conflit reprend l'expression de l'index unique (lower(name)), entre doubles parenthèses
    ON CONFLICT ((lower(name))) DO NOTHING;

    -- ---------------------------------------------------------------------------------------------
    -- 3. Produits et paramètres de simulation.
    --    Les 15 premiers sont ceux des versions précédentes de la démo (mêmes valeurs) ; les 11 suivants
    --    ont rejoint le catalogue plus tard (since_days_ago) ou dès le début (NULL).
    --
    --    stock          : stock ACTUEL (fin de l'histoire)
    --    daily_rate     : consommation habituelle par jour ouvré, cette année, hors saison
    --    out_lot        : quantité typique d'une sortie (une poignée de 25 vis, une bobine...)
    --    cover_days     : jours ouvrés de consommation couverts par une commande
    --    demo_every/qty : 30 derniers jours, une sortie de demo_qty tous les demo_every jours ouvrés
    --    recent_*       : idem sur les 6 derniers jours (permet une hausse récente) ; 0 = aucune sortie
    --
    --    Profils des 30 derniers jours (statuts calculés par ForecastCalculator) :
    --      FIL-TPU-RED  rupture (stock 0, sorties récentes)      ELE-ESP32   CRITIQUE (rupture avant le délai)
    --      FIL-PLA-WHT, CON-IPA-1L, VIS-M4-16, BOI-PEU-3MM       À COMMANDER (au seuil ou dessous)
    --      FIL-PETG-CLR, VIS-M4-16, BOI-PEU-3MM                  hausse inhabituelle de consommation
    --      ELE-NEMA17, ELE-RES-220                               aucune sortie depuis 30 jours
    --      tous les autres                                       OK
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_products (sku, name, unit, stock, min_threshold, pack_size, unit_price, supplier_name,
                                     since_days_ago, daily_rate, out_lot, cover_days,
                                     demo_every, demo_qty, recent_every, recent_qty) ON COMMIT DROP AS
    VALUES
    -- Produits historiques de la démo
    ('FIL-PLA-BLK',  'Filament PLA noir 1,75 mm (1 kg)',                  'bobine', 12,  5,   4,   22.90, 'Filaments Benelux',   NULL::int, 0.50, 1,  30,  2, 1,  2, 1),
    ('FIL-PLA-WHT',  'Filament PLA blanc 1,75 mm (1 kg)',                 'bobine', 3,   5,   4,   22.90, 'Filaments Benelux',   NULL,      0.45, 1,  30,  2, 1,  2, 1),
    ('FIL-PETG-CLR', 'Filament PETG transparent 1,75 mm (1 kg)',          'bobine', 6,   3,   2,   27.50, 'Filaments Benelux',   NULL,      0.25, 1,  40,  4, 1,  1, 1),
    ('FIL-TPU-RED',  'Filament TPU flexible rouge 1,75 mm (500 g)',       'bobine', 0,   2,   2,   34.00, 'Filaments Benelux',   NULL,      0.20, 1,  40,  2, 1,  2, 1),
    ('VIS-M3-10',    'Vis CHC M3 x 10 mm inox',                           'pièce',  850, 200, 100, 0.08,  'Visserie Express',    NULL,      25,   25, 40,  1, 25, 1, 25),
    ('VIS-M4-16',    'Vis CHC M4 x 16 mm inox',                           'pièce',  150, 200, 100, 0.11,  'Visserie Express',    NULL,      6,    10, 40,  2, 10, 1, 20),
    ('ECR-M3',       'Écrou hexagonal M3 inox',                           'pièce',  600, 200, 100, 0.04,  'Visserie Express',    NULL,      15,   15, 40,  1, 15, 1, 15),
    ('INS-M3',       'Insert fileté laiton M3 (à chaud)',                 'pièce',  300, 100, 50,  0.15,  'Visserie Express',    NULL,      5,    10, 40,  2, 10, 2, 10),
    ('ELE-ESP32',    'Carte de développement ESP32',                      'pièce',  4,   10,  5,   7.90,  'ElectroComposants',   NULL,      0.70, 1,  40,  1, 1,  1, 1),
    ('ELE-NEMA17',   'Moteur pas-à-pas NEMA 17',                          'pièce',  6,   4,   2,   14.50, 'ElectroComposants',   NULL,      0.15, 1,  40,  0, 0,  0, 0),
    ('ELE-LED-R5',   'LED rouge 5 mm',                                    'pièce',  420, 100, 100, 0.06,  'ElectroComposants',   NULL,      5,    10, 60,  2, 10, 2, 10),
    ('ELE-RES-220',  'Résistance 220 ohms 1/4 W',                         'pièce',  500, 200, 100, 0.02,  'ElectroComposants',   NULL,      3,    10, 150, 0, 0,  0, 0),
    ('CON-IPA-1L',   'Alcool isopropylique 99 % (1 L)',                   'litre',  3,   3,   6,   9.80,  'Atelier Fournitures', NULL,      0.40, 1,  40,  2, 1,  2, 1),
    ('CON-PEI-235',  'Plateau d''impression PEI texturé 235 mm',          'pièce',  2,   1,   1,   29.00, 'Atelier Fournitures', NULL,      0.12, 1,  40,  8, 1,  8, 1),
    ('CON-MDF-3MM',  'Panneau MDF 3 mm pour découpe laser (60 x 40 cm)',  'pièce',  40,  15,  10,  2.35,  'Atelier Fournitures', NULL,      1.20, 2,  40,  2, 2,  2, 2),
    -- Produits arrivés ensuite au catalogue (since_days_ago = il y a combien de jours)
    ('FIL-PETG-BLK', 'Filament PETG noir 1,75 mm (1 kg)',                 'bobine', 9,   4,   2,   26.90, 'Filaments Benelux',   NULL,      0.35, 1,  40,  3, 1,  3, 1),
    ('FIL-ASA-GRY',  'Filament ASA gris 1,75 mm (1 kg)',                  'bobine', 5,   2,   2,   31.50, 'Filaments Benelux',   600,       0.20, 1,  40,  5, 1,  5, 1),
    ('RES-STD-GRY',  'Résine photopolymère standard grise (1 L)',         'flacon', 4,   2,   2,   39.00, 'Filaments Benelux',   300,       0.15, 1,  40,  6, 1,  6, 1),
    ('VIS-RON-M3',   'Rondelle M3 inox (DIN 125)',                        'pièce',  900, 300, 200, 0.02,  'Visserie Express',    NULL,      20,   20, 40,  1, 20, 1, 20),
    ('ECR-M4',       'Écrou hexagonal M4 inox',                           'pièce',  450, 150, 100, 0.05,  'Visserie Express',    900,       8,    10, 40,  1, 10, 1, 10),
    ('ELE-DHT22',    'Capteur de température et d''humidité DHT22',       'pièce',  14,  5,   5,   3.40,  'ElectroComposants',   570,       0.20, 1,  40,  4, 1,  4, 1),
    ('ELE-ETAIN-08', 'Fil d''étain sans plomb 0,8 mm (250 g)',            'bobine', 3,   2,   1,   18.50, 'ElectroComposants',   NULL,      0.08, 1,  40,  10, 1, 10, 1),
    ('CON-GANT-NIT', 'Gants en nitrile taille L (boîte de 100)',          'boîte',  7,   4,   5,   11.90, 'Atelier Fournitures', NULL,      0.20, 1,  40,  4, 1,  4, 1),
    ('OUT-FORET-3',  'Foret HSS 3 mm',                                    'pièce',  16,  10,  10,  1.20,  'Atelier Fournitures', 270,       0.25, 1,  40,  4, 1,  4, 1),
    ('ACR-3MM-CLR',  'Feuille acrylique transparente 3 mm (60 x 40 cm)',  'pièce',  22,  8,   5,   8.90,  'Matériaux Laser Wallonie', 820,  0.40, 1,  40,  2, 1,  2, 1),
    -- Gros projet client en cours : consommation qui s'envole sur la dernière semaine
    ('BOI-PEU-3MM',  'Panneau peuplier 3 mm pour découpe laser (60 x 40 cm)', 'pièce', 18, 20, 10, 3.20,  'Matériaux Laser Wallonie', 690,  0.80, 2,  40,  2, 2,  1, 6);

    -- Le stock actuel est posé directement : l'historique reconstitué ci-dessous y mène exactement
    -- Délai du produit (V13) = délai habituel de son fournisseur : le profil de démonstration ne change pas
    INSERT INTO products (sku, name, unit, current_stock, min_threshold, pack_size, unit_price, lead_time_days, supplier_id)
    SELECT dp.sku, dp.name, dp.unit, dp.stock, dp.min_threshold, dp.pack_size, dp.unit_price, s.lead_time_days, s.id
    FROM demo_products dp
    -- Fournisseur retrouvé par son nom : les id générés peuvent différer d'une base à l'autre
    JOIN suppliers s ON lower(s.name) = lower(dp.supplier_name);

    -- Bons encore ouverts aujourd'hui (aucune réception) :
    --   - ElectroComposants : validé il y a 12 jours, livraison prévue il y a 2 jours → EN RETARD ;
    --   - Visserie Express  : validé hier, livraison prévue demain → en cours.
    -- Ce sont les bons les plus récents de leur fournisseur, et leurs produits ne reçoivent plus rien
    -- après leur validation (on ne recommande pas un produit qu'on vient de recevoir).
    CREATE TEMP TABLE demo_open_orders (supplier_name, sku, quantity, validated_days_ago, delivery_in_days) ON COMMIT DROP AS
    VALUES
        ('ElectroComposants', 'ELE-ESP32', 10,  12, -2),
        ('Visserie Express',  'VIS-M4-16', 200, 1,  1);

    -- Bon soumis à l'approbation du responsable (étape 8b) : le gros projet client (consommation inhabituelle
    -- du peuplier) a poussé le magasinier à préparer une grosse commande, au-delà du seuil d'approbation
    -- (500 € par défaut) : 150 × 3,20 € + 10 × 8,90 € = 569,00 €. Quantités en multiples du conditionnement.
    -- Aucune réception ni date de livraison : il n'a pas encore été envoyé au fournisseur, il ne change donc
    -- ni le stock, ni les quantités « déjà en commande », ni les livraisons en retard.
    CREATE TEMP TABLE demo_pending_orders (supplier_name, sku, quantity) ON COMMIT DROP AS
    VALUES
        ('Matériaux Laser Wallonie', 'BOI-PEU-3MM', 150),
        ('Matériaux Laser Wallonie', 'ACR-3MM-CLR', 10);

    -- ---------------------------------------------------------------------------------------------
    -- 4. Calendrier : un jour par ligne, du 1er janvier N-2 à hier.
    --    is_workday : jour de semaine, hors jours fériés fixes et fermeture du 24/12 au 01/01 ;
    --                 sur les 30 derniers jours, tous les jours de semaine (profil de démo constant).
    --    is_active  : un mouvement de stock est possible ce jour-là (jour ouvré, sauf J-7 et J-30).
    --    season     : activité du mois (creux en juillet-août et en décembre).
    --    growth     : l'atelier grandit : −12 % d'activité par année passée.
    --    demo_rank  : sur les 30 derniers jours, rang du jour ouvré en partant d'hier (1, 2, 3...).
    --    next_active_day : premier jour, à partir de celui-ci, où un mouvement est possible (NULL s'il
    --                 n'y en a plus d'ici hier) : sert à reporter une livraison au jour ouvré suivant.
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_days ON COMMIT DROP AS
    WITH calendar AS (
        SELECT d::date AS day, v_today - d::date AS days_ago, extract(isodow FROM d)::int AS weekday
        FROM generate_series(v_start, v_today - 1, interval '1 day') AS d
    ),
    workdays AS (
        SELECT c.*,
               c.weekday <= 5
               AND (c.days_ago <= 29
                    OR (to_char(c.day, 'MM-DD') NOT IN ('01-01', '05-01', '07-21', '08-15', '11-01', '11-11')
                        AND to_char(c.day, 'MM-DD') < '12-24')) AS is_workday
        FROM calendar c
    ),
    active AS (
        SELECT w.*, w.is_workday AND w.days_ago NOT IN (7, 30) AS is_active
        FROM workdays w
    )
    SELECT a.*,
           (ARRAY[0.90, 1.00, 1.05, 1.00, 0.95, 1.00, 0.80, 0.40, 1.10, 1.10, 1.05, 0.85])
               [extract(month FROM a.day)::int] AS season,
           power(0.88, v_year_n - extract(year FROM a.day)::int) AS growth,
           CASE WHEN a.is_active AND a.days_ago <= 29
                THEN row_number() OVER (PARTITION BY a.is_active AND a.days_ago <= 29 ORDER BY a.day DESC)
           END AS demo_rank,
           -- En parcourant les jours du plus récent au plus ancien : le plus petit jour actif vu jusqu'ici
           min(a.day) FILTER (WHERE a.is_active) OVER (ORDER BY a.day DESC) AS next_active_day
    FROM active a;

    -- Produits avec leurs paramètres, leur fournisseur et leurs dates clés
    CREATE TEMP TABLE demo_catalog ON COMMIT DROP AS
    SELECT p.id AS product_id, dp.*, s.id AS supplier_id, s.lead_time_days, ds.order_weekdays,
           -- Arrivée au catalogue : premier jour ouvré à partir de la date prévue (jamais avant le 1er janvier N-2)
           (SELECT min(d.day) FROM demo_days d
            WHERE d.is_active AND d.day >= greatest(v_start, v_today - coalesce(dp.since_days_ago, 100000))) AS since_day,
           -- Produit d'un bon ouvert : aucune réception à partir de la validation de ce bon
           coalesce((SELECT min(v_today - o.validated_days_ago) FROM demo_open_orders o WHERE o.sku = dp.sku),
                    v_today) AS no_reception_from
    FROM demo_products dp
    JOIN products p ON p.sku = dp.sku
    JOIN suppliers s ON s.id = p.supplier_id
    JOIN demo_suppliers ds ON lower(ds.name) = lower(s.name);

    -- ---------------------------------------------------------------------------------------------
    -- 5. Sorties de stock (OUT) : au plus une par produit et par jour ouvré.
    --    Historique : attendu = consommation × saison × croissance × aléa (entre 0,6 et 1,4), exprimé en
    --    « lots » ; la partie entière donne le nombre de lots, la partie décimale la chance d'un lot de plus.
    --    30 derniers jours : profil de démonstration fixe (voir demo_every / recent_every).
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_outs ON COMMIT DROP AS
    SELECT c.product_id, c.sku, d.day, q.quantity
    FROM demo_catalog c
    JOIN demo_days d ON d.is_active AND d.day >= c.since_day
    CROSS JOIN LATERAL (
        SELECT c.daily_rate * d.season * d.growth
                   * (0.6 + 0.8 * pg_temp.demo_alea(c.sku || '|' || d.day || '|volume')) / c.out_lot AS lots
    ) expected
    CROSS JOIN LATERAL (
        SELECT CASE
                   WHEN d.days_ago <= 6 THEN
                       CASE WHEN c.recent_every > 0 AND d.demo_rank % c.recent_every = 0 THEN c.recent_qty ELSE 0 END
                   WHEN d.days_ago <= 29 THEN
                       CASE WHEN c.demo_every > 0 AND d.demo_rank % c.demo_every = 0 THEN c.demo_qty ELSE 0 END
                   ELSE c.out_lot * (floor(expected.lots)::int
                        + CASE WHEN pg_temp.demo_alea(c.sku || '|' || d.day || '|lot') < expected.lots - floor(expected.lots)
                               THEN 1 ELSE 0 END)
               END AS quantity
    ) q
    WHERE q.quantity > 0;

    -- ---------------------------------------------------------------------------------------------
    -- 6. Jours de commande et jours de livraison de chaque fournisseur.
    --    Livraison = jour de commande + délai, plus un retard éventuel (85 % à l'heure, 10 % avec 1 à 2 jours
    --    de retard, 5 % avec 3 à 6 jours), reportée au jour ouvré suivant si besoin (jour férié...).
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_order_days ON COMMIT DROP AS
    SELECT s.id AS supplier_id, s.name AS supplier_name, s.lead_time_days, d.day AS order_day,
           pg_temp.demo_alea(s.name || '|' || d.day || '|retard') AS delay_alea
    FROM suppliers s
    JOIN demo_suppliers ds ON lower(ds.name) = lower(s.name)
    JOIN demo_days d ON d.is_workday AND d.weekday = ANY (ds.order_weekdays)
    -- Les bons ouverts de la démo restent les plus récents de leur fournisseur
    WHERE d.day < coalesce((SELECT min(v_today - o.validated_days_ago) FROM demo_open_orders o
                            WHERE lower(o.supplier_name) = lower(s.name)), v_today);

    CREATE TEMP TABLE demo_slots ON COMMIT DROP AS
    WITH deliveries AS (
        SELECT od.supplier_id, od.order_day, d.next_active_day AS reception_day
        FROM demo_order_days od
        -- Pas de ligne de calendrier au-delà d'hier : une livraison prévue à partir d'aujourd'hui disparaît
        JOIN demo_days d ON d.day = od.order_day + od.lead_time_days
                                    + CASE WHEN od.delay_alea < 0.85 THEN 0
                                           WHEN od.delay_alea < 0.95 THEN 1 + (od.delay_alea * 1000)::int % 2
                                           ELSE 3 + (od.delay_alea * 1000)::int % 4 END
    ),
    ordered AS (
        SELECT dl.*, max(dl.reception_day) OVER (PARTITION BY dl.supplier_id ORDER BY dl.order_day
                                                 ROWS BETWEEN UNBOUNDED PRECEDING AND 1 PRECEDING) AS previous_reception
        FROM deliveries dl
        -- Pas de livraison aujourd'hui ni dans le futur : ces bons-là seraient encore ouverts
        WHERE dl.reception_day IS NOT NULL
    )
    -- Une commande livrée en retard ne doit pas arriver après la suivante : on garde un seul jour de commande
    -- par jour de livraison, dans l'ordre chronologique
    SELECT supplier_id, order_day, reception_day FROM ordered
    WHERE previous_reception IS NULL OR reception_day > previous_reception;

    -- ---------------------------------------------------------------------------------------------
    -- 7. Régularisations d'inventaire (écart entre le stock compté et le stock théorique) :
    --    - inventaire annuel, le dernier jour ouvré avant le 24 décembre : un écart pour ~60 % des produits ;
    --    - contrôles ponctuels, rares (~1 par produit sur la période).
    --    Écart de 1 à 4 jours de consommation ; 60 % des écarts sont des manques (sortie).
    --    Le sens définitif est fixé pendant la reconstitution (une entrée ne peut pas dépasser le stock).
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_regularizations ON COMMIT DROP AS
    WITH annual_days AS (
        SELECT max(d.day) AS day FROM demo_days d
        WHERE d.is_active AND d.days_ago >= 35 AND to_char(d.day, 'MM-DD') <= '12-23'
        GROUP BY extract(year FROM d.day)
        HAVING to_char(max(d.day), 'MM') = '12'
    ),
    counts AS (
        SELECT c.product_id, c.sku, c.daily_rate, a.day FROM demo_catalog c
        JOIN annual_days a ON a.day > c.since_day
        WHERE pg_temp.demo_alea(c.sku || '|' || a.day || '|inventaire') >= 0.40
        UNION
        SELECT c.product_id, c.sku, c.daily_rate, d.day FROM demo_catalog c
        JOIN demo_days d ON d.is_active AND d.days_ago >= 35 AND d.day > c.since_day
        WHERE pg_temp.demo_alea(c.sku || '|' || d.day || '|controle') < 0.0015
    )
    SELECT product_id, day,
           CASE WHEN pg_temp.demo_alea(sku || '|' || day || '|sens') < 0.60 THEN -1 ELSE 1 END
               * greatest(1, round(daily_rate * (1 + 3 * pg_temp.demo_alea(sku || '|' || day || '|ecart'))))::int AS delta
    FROM counts;

    -- ---------------------------------------------------------------------------------------------
    -- 8. Reconstitution à rebours, produit par produit (voir le principe en tête de fichier).
    --    Ordre des événements d'une journée : inventaire initial 8 h, réception 8 h 30, sorties 10 h - 17 h,
    --    régularisation 17 h 30. En remontant le temps, on les « défait » donc dans l'ordre inverse.
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_receptions (product_id bigint, supplier_id bigint, order_day date, reception_day date,
                                       quantity int) ON COMMIT DROP;
    CREATE TEMP TABLE demo_applied_regularizations (product_id bigint, day date, delta int) ON COMMIT DROP;
    CREATE TEMP TABLE demo_initial_stocks (product_id bigint, day date, quantity int) ON COMMIT DROP;

    FOR v_product IN SELECT * FROM demo_catalog ORDER BY product_id LOOP
        -- Une case par jour de calendrier : indice i = jour v_start + i - 1
        SELECT array_agg(coalesce(o.quantity, 0) ORDER BY d.day),
               array_agg(sl.order_day ORDER BY d.day),
               array_agg(coalesce(r.delta, 0) ORDER BY d.day)
          INTO v_outs, v_slots, v_regs
          FROM demo_days d
          LEFT JOIN demo_outs o ON o.product_id = v_product.product_id AND o.day = d.day
          LEFT JOIN demo_slots sl ON sl.supplier_id = v_product.supplier_id AND sl.reception_day = d.day
          LEFT JOIN demo_regularizations r ON r.product_id = v_product.product_id AND r.day = d.day;

        v_stock := v_product.stock;   -- stock actuel : point de départ de la remontée
        FOR i IN REVERSE array_length(v_outs, 1) .. (v_product.since_day - v_start + 1) LOOP
            v_day := v_start + i - 1;

            -- 17 h 30 : régularisation. Une entrée de N n'est possible que si le stock d'avant (stock − N) >= 0,
            -- sinon l'écart est enregistré comme un manque (sortie)
            IF v_regs[i] <> 0 THEN
                v_delta := CASE WHEN v_regs[i] > v_stock THEN -v_regs[i] ELSE v_regs[i] END;
                INSERT INTO demo_applied_regularizations VALUES (v_product.product_id, v_day, v_delta);
                v_stock := v_stock - v_delta;
            END IF;

            -- 10 h - 17 h : les sorties du jour. Avant elles, le stock était plus haut d'autant
            v_stock := v_stock + v_outs[i];

            -- 8 h 30 : une livraison du fournisseur est possible ce jour-là
            IF v_slots[i] IS NOT NULL AND v_slots[i] >= v_product.since_day AND v_day < v_product.no_reception_from THEN
                -- Quantité commandée : cover_days jours de consommation (à ±20 %), en colis entiers
                v_qty := greatest(1, ceil(v_product.daily_rate * power(0.88, v_year_n - extract(year FROM v_day)::int)
                                          * v_product.cover_days
                                          * (0.8 + 0.4 * pg_temp.demo_alea(v_product.sku || '|' || v_day || '|commande'))
                                          / v_product.pack_size))::int * v_product.pack_size;
                -- Point bas : stock restant à l'arrivée de la livraison, autour du seuil minimum (50 % à 120 %)
                v_low := round(v_product.min_threshold
                               * (0.5 + 0.7 * pg_temp.demo_alea(v_product.sku || '|' || v_day || '|point-bas')));
                IF v_stock - v_qty >= v_low THEN
                    INSERT INTO demo_receptions VALUES (v_product.product_id, v_product.supplier_id, v_slots[i], v_day, v_qty);
                    v_stock := v_stock - v_qty;
                END IF;
            END IF;
        END LOOP;

        -- 8 h, jour d'arrivée du produit : ce qui reste est le stock de départ
        IF v_stock > 0 THEN
            INSERT INTO demo_initial_stocks VALUES (v_product.product_id, v_product.since_day, v_stock);
        END IF;
    END LOOP;

    -- ---------------------------------------------------------------------------------------------
    -- 9. Bons de commande : un bon par fournisseur et par jour de commande ayant au moins une réception.
    --    Prix unitaire figé sur la ligne : prix actuel, −4 % l'an dernier, −8 % il y a deux ans.
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_orders (
        order_key              int GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
        supplier_id            bigint,
        order_day              date,     -- jour de validation
        reception_day          date,     -- jour de livraison (NULL : bon annulé ou encore ouvert)
        status                 text,
        expected_delivery_date date,
        validated_at           timestamptz,
        created_at             timestamptz,
        created_by             bigint,
        submitted_at           timestamptz,  -- soumission à approbation (bon PENDING_APPROVAL uniquement)
        submitted_by           bigint,
        reference              text
    ) ON COMMIT DROP;
    CREATE TEMP TABLE demo_lines (order_key int, product_id bigint, quantity_ordered int, quantity_received int,
                                  unit_price numeric(10, 2)) ON COMMIT DROP;

    INSERT INTO demo_orders (supplier_id, order_day, reception_day, status)
    SELECT supplier_id, order_day, min(reception_day), 'RECEIVED'
    FROM demo_receptions GROUP BY supplier_id, order_day;

    INSERT INTO demo_lines (order_key, product_id, quantity_ordered, quantity_received)
    SELECT o.order_key, r.product_id, r.quantity, r.quantity
    FROM demo_receptions r
    JOIN demo_orders o ON o.supplier_id = r.supplier_id AND o.order_day = r.order_day;

    -- Bons soldés (~3 % des bons livrés il y a plus de 60 jours) : le fournisseur n'a jamais livré
    -- un ou deux colis de la plus grosse ligne ; le magasinier a soldé le bon (le reliquat n'est plus attendu)
    UPDATE demo_orders SET status = 'CLOSED'
    WHERE reception_day <= v_today - 60
      AND pg_temp.demo_alea(supplier_id || '|' || order_day || '|incident') < 0.03;

    UPDATE demo_lines l
    SET quantity_ordered = l.quantity_ordered
        + c.pack_size * (1 + (pg_temp.demo_alea(o.order_key || '|reliquat') * 2)::int % 2)
    FROM demo_orders o, demo_catalog c
    WHERE o.order_key = l.order_key AND o.status = 'CLOSED' AND c.product_id = l.product_id
      AND l.product_id = (SELECT l2.product_id FROM demo_lines l2 WHERE l2.order_key = l.order_key
                          ORDER BY l2.quantity_ordered DESC, l2.product_id LIMIT 1);

    -- Bons annulés (~1 % des jours de commande anciens) : une ligne, aucune réception
    INSERT INTO demo_orders (supplier_id, order_day, status)
    SELECT od.supplier_id, od.order_day, 'CANCELLED'
    FROM demo_order_days od
    WHERE od.order_day <= v_today - 60
      AND pg_temp.demo_alea(od.supplier_name || '|' || od.order_day || '|annulation') < 0.012
      AND NOT EXISTS (SELECT 1 FROM demo_orders o WHERE o.supplier_id = od.supplier_id AND o.order_day = od.order_day);

    INSERT INTO demo_lines (order_key, product_id, quantity_ordered, quantity_received)
    SELECT o.order_key, chosen.product_id, chosen.pack_size * (2 + (chosen.alea * 100)::int % 3), 0
    FROM demo_orders o
    CROSS JOIN LATERAL (
        SELECT c.product_id, c.pack_size, pg_temp.demo_alea(c.sku || '|' || o.order_day || '|annulation') AS alea
        FROM demo_catalog c
        WHERE c.supplier_id = o.supplier_id AND c.since_day <= o.order_day
        ORDER BY 3 LIMIT 1
    ) chosen
    WHERE o.status = 'CANCELLED';

    -- Dates des bons historiques : validation entre 9 h 30 et 12 h (heure de Bruxelles), brouillon créé
    -- 5 à 90 minutes plus tôt ; livraison prévue = jour de validation + délai le plus long des produits du bon
    -- (ici égal à celui du fournisseur : chaque produit de démo reçoit le délai de son fournisseur)
    UPDATE demo_orders o
    SET validated_at = (o.order_day + interval '9 hours 30 minutes'
                        + make_interval(mins => (pg_temp.demo_alea(o.supplier_id || '|' || o.order_day || '|heure') * 150)::int))
                       AT TIME ZONE 'Europe/Brussels',
        expected_delivery_date = o.order_day + s.lead_time_days,
        created_by = CASE WHEN pg_temp.demo_alea(o.supplier_id || '|' || o.order_day || '|auteur') < 0.80
                          THEN v_magasinier ELSE v_responsable END
    FROM suppliers s
    WHERE s.id = o.supplier_id;

    UPDATE demo_orders
    SET created_at = validated_at
        - make_interval(mins => 5 + (pg_temp.demo_alea(supplier_id || '|' || order_day || '|brouillon') * 85)::int);

    -- Bons ouverts de la démo : validés, aucune réception, au prix actuel, sans justification (saisis à la main)
    WITH inserted AS (
        INSERT INTO demo_orders (supplier_id, order_day, status, expected_delivery_date, validated_at, created_at, created_by)
        SELECT s.id, v_today - o.validated_days_ago, 'VALIDATED', v_today + o.delivery_in_days,
               now() - make_interval(days => o.validated_days_ago),
               -- Brouillon créé une heure avant sa validation
               now() - make_interval(days => o.validated_days_ago) - interval '1 hour',
               v_magasinier
        FROM demo_open_orders o
        JOIN suppliers s ON lower(s.name) = lower(o.supplier_name)
        RETURNING order_key, supplier_id
    )
    INSERT INTO demo_lines (order_key, product_id, quantity_ordered, quantity_received, unit_price)
    SELECT i.order_key, p.id, o.quantity, 0, p.unit_price
    FROM inserted i
    JOIN suppliers s ON s.id = i.supplier_id
    JOIN demo_open_orders o ON lower(o.supplier_name) = lower(s.name)
    JOIN products p ON p.sku = o.sku;

    -- Bon à approuver de la démo. Inséré APRÈS la mise à jour des dates des bons historiques (qui le
    -- rendrait « validé »). Créé avant-hier, soumis hier par le magasinier ; ni validation ni livraison
    -- prévue (contrainte ck_purchase_orders_validation_dates). Lignes au prix actuel, sans justification.
    -- order_day reste NULL : ce bon n'a pas de jour de validation.
    WITH inserted AS (
        INSERT INTO demo_orders (supplier_id, status, created_at, created_by, submitted_at, submitted_by)
        SELECT DISTINCT s.id, 'PENDING_APPROVAL', now() - interval '2 days', v_magasinier,
               now() - interval '1 day', v_magasinier
        FROM demo_pending_orders o
        JOIN suppliers s ON lower(s.name) = lower(o.supplier_name)
        RETURNING order_key, supplier_id
    )
    INSERT INTO demo_lines (order_key, product_id, quantity_ordered, quantity_received, unit_price)
    SELECT i.order_key, p.id, o.quantity, 0, p.unit_price
    FROM inserted i
    JOIN suppliers s ON s.id = i.supplier_id
    JOIN demo_pending_orders o ON lower(o.supplier_name) = lower(s.name)
    JOIN products p ON p.sku = o.sku;

    -- Prix figés des lignes historiques (2 décimales, jamais 0)
    UPDATE demo_lines l
    SET unit_price = greatest(0.01, round(p.unit_price
                     * CASE v_year_n - extract(year FROM o.order_day)::int WHEN 0 THEN 1 WHEN 1 THEN 0.96 ELSE 0.92 END, 2))
    FROM demo_orders o, products p
    WHERE o.order_key = l.order_key AND p.id = l.product_id AND l.unit_price IS NULL;

    -- Références BC-AAAA-NNNN dans l'ordre chronologique, tirées de la MÊME séquence que l'application :
    -- on réserve d'un coup les numéros nécessaires, un bon créé ensuite par l'application aura donc
    -- toujours un numéro plus grand (aucune collision possible).
    SELECT count(*) INTO v_order_count FROM demo_orders;
    v_first_number := nextval('purchase_order_reference_seq');
    PERFORM setval('purchase_order_reference_seq', v_first_number + v_order_count - 1);
    UPDATE demo_orders o
    SET reference = 'BC-' || to_char(o.created_at AT TIME ZONE 'Europe/Brussels', 'YYYY') || '-'
                    || lpad((v_first_number + n.rank - 1)::text, 4, '0')
    FROM (SELECT order_key, row_number() OVER (ORDER BY created_at, order_key) AS rank FROM demo_orders) n
    WHERE n.order_key = o.order_key;

    -- ---------------------------------------------------------------------------------------------
    -- 10. Mouvements de stock, en heure locale de Bruxelles (convertie en instant absolu à l'insertion).
    -- ---------------------------------------------------------------------------------------------
    CREATE TEMP TABLE demo_moves (product_id bigint, type text, quantity int, reason text, created_by bigint,
                                  local_at timestamp, order_key int) ON COMMIT DROP;

    -- Inventaire initial à 8 h, le jour d'arrivée du produit dans le catalogue
    INSERT INTO demo_moves
    SELECT product_id, 'IN', quantity, 'Inventaire initial', v_magasinier, day + interval '8 hours', NULL
    FROM demo_initial_stocks;

    -- Sorties entre 10 h et 16 h 59 ; motif et auteur tirés de l'aléa (Marc 70 %, Rita 30 %)
    INSERT INTO demo_moves
    SELECT o.product_id, 'OUT', o.quantity,
           CASE WHEN a.motif < 0.38 THEN 'Atelier'
                WHEN a.motif < 0.62 THEN 'Projet client'
                WHEN a.motif < 0.77 THEN 'Prototype'
                WHEN a.motif < 0.89 THEN 'Maintenance'
                WHEN a.motif < 0.98 THEN 'Formation'
                ELSE 'Casse / perte' END,
           CASE WHEN a.author < 0.70 THEN v_magasinier ELSE v_responsable END,
           o.day + interval '10 hours' + make_interval(mins => (a.minute * 420)::int % 420),
           NULL
    FROM demo_outs o
    CROSS JOIN LATERAL (
        SELECT pg_temp.demo_alea(o.sku || '|' || o.day || '|motif')  AS motif,
               pg_temp.demo_alea(o.sku || '|' || o.day || '|auteur') AS author,
               pg_temp.demo_alea(o.sku || '|' || o.day || '|minute') AS minute
    ) a;

    -- Régularisations à 17 h 30, saisies par la responsable (elle valide l'inventaire)
    INSERT INTO demo_moves
    SELECT product_id, CASE WHEN delta > 0 THEN 'IN' ELSE 'OUT' END, abs(delta), 'Régularisation d''inventaire',
           v_responsable, day + interval '17 hours 30 minutes', NULL
    FROM demo_applied_regularizations;

    -- Réceptions entre 8 h 30 et 9 h 29 : une entrée par ligne livrée (motif complété plus bas par la référence)
    INSERT INTO demo_moves
    SELECT l.product_id, 'IN', l.quantity_received, NULL,
           CASE WHEN pg_temp.demo_alea(o.order_key || '|reception') < 0.85 THEN v_magasinier ELSE v_responsable END,
           o.reception_day + interval '8 hours 30 minutes'
               + make_interval(mins => (pg_temp.demo_alea(o.supplier_id || '|' || o.reception_day || '|livreur') * 60)::int % 60),
           o.order_key
    FROM demo_lines l
    JOIN demo_orders o ON o.order_key = l.order_key
    WHERE l.quantity_received > 0;

    -- Livraisons en deux fois (~5 % des bons livrés il y a plus de 60 jours) : un tiers de la plus grosse
    -- ligne arrive 2 à 6 jours plus tard. Retenu seulement si le stock, plus bas entre les deux livraisons,
    -- reste positif, et si le produit n'a pas déjà une autre livraison ce jour-là.
    CREATE TEMP TABLE demo_splits ON COMMIT DROP AS
    WITH candidates AS (
        SELECT o.order_key, l.product_id, m.local_at AS first_at,
               CASE WHEN l.quantity_received / 3 >= c.pack_size THEN (l.quantity_received / 3 / c.pack_size) * c.pack_size
                    ELSE l.quantity_received / 3 END AS second_quantity,
               d.next_active_day + interval '8 hours 45 minutes' AS second_at
        FROM demo_orders o
        JOIN demo_lines l ON l.order_key = o.order_key
        JOIN demo_catalog c ON c.product_id = l.product_id
        JOIN demo_moves m ON m.order_key = o.order_key AND m.product_id = l.product_id
        JOIN demo_days d ON d.day = o.reception_day + 2 + (pg_temp.demo_alea(o.order_key || '|complement') * 5)::int % 5
        WHERE o.status = 'RECEIVED' AND o.reception_day <= v_today - 60
          AND pg_temp.demo_alea(o.supplier_id || '|' || o.order_day || '|incident') BETWEEN 0.03 AND 0.08
          AND l.product_id = (SELECT l2.product_id FROM demo_lines l2 WHERE l2.order_key = o.order_key
                              ORDER BY l2.quantity_received DESC, l2.product_id LIMIT 1)
    )
    SELECT c.* FROM candidates c
    WHERE c.second_quantity >= 1 AND c.second_at IS NOT NULL
      AND NOT EXISTS (
          SELECT 1 FROM (
              SELECT m.local_at,
                     sum(CASE WHEN m.type = 'IN' THEN m.quantity ELSE -m.quantity END) OVER (ORDER BY m.local_at) AS stock_after
              FROM demo_moves m WHERE m.product_id = c.product_id
          ) t
          WHERE t.local_at >= c.first_at AND t.local_at < c.second_at AND t.stock_after < c.second_quantity)
      AND NOT EXISTS (
          SELECT 1 FROM demo_moves m
          WHERE m.product_id = c.product_id AND m.order_key IS NOT NULL AND m.local_at::date = c.second_at::date);

    UPDATE demo_moves m SET quantity = m.quantity - s.second_quantity
    FROM demo_splits s
    WHERE m.order_key = s.order_key AND m.product_id = s.product_id;

    INSERT INTO demo_moves
    SELECT s.product_id, 'IN', s.second_quantity, NULL, v_magasinier, s.second_at, s.order_key
    FROM demo_splits s;

    -- ---------------------------------------------------------------------------------------------
    -- 11. Écriture dans les vraies tables.
    -- ---------------------------------------------------------------------------------------------
    -- validated_by reste NULL pour tout l'historique : aucune règle d'approbation n'existait encore
    INSERT INTO purchase_orders (reference, supplier_id, status, created_at, created_by, validated_at, expected_delivery_date,
                                 submitted_at, submitted_by)
    SELECT reference, supplier_id, status, created_at, created_by, validated_at, expected_delivery_date,
           submitted_at, submitted_by
    FROM demo_orders
    ORDER BY created_at;

    -- Lignes historiques sans justification : seules les propositions automatiques en ont une
    INSERT INTO purchase_order_lines (purchase_order_id, product_id, quantity_ordered, quantity_received, unit_price)
    SELECT po.id, l.product_id, l.quantity_ordered, l.quantity_received, l.unit_price
    FROM demo_lines l
    JOIN demo_orders o ON o.order_key = l.order_key
    JOIN purchase_orders po ON po.reference = o.reference
    ORDER BY po.id, l.product_id;

    -- Demande d'approbation du bon de démo, destinée aux seuls responsables, non lue, datée de la soumission.
    -- Même texte que NotificationMessages.approvalRequested (même principe que le motif « Réception du bon … »
    -- recopié de ReceptionService) : à garder en phase si le message du backend change.
    -- Montant au format de FrenchFormat.amount (« 1 234,50 € ») : to_char produit « 1,234.50 », translate
    -- remplace la virgule des milliers par une espace insécable (chr(160)) et le point par une virgule ;
    -- l'euro est lui aussi précédé d'une espace insécable.
    INSERT INTO notifications (type, message, purchase_order_id, target_role, is_read, created_at)
    SELECT 'APPROVAL_REQUESTED',
           format('Bon %s de %s à approuver (%s), soumis par %s.',
                  po.reference, s.name,
                  translate(to_char(t.total, 'FM999,999,990.00'), ',.', chr(160) || ',') || chr(160) || '€',
                  coalesce(u.full_name, 'un utilisateur')),
           po.id, 'RESPONSABLE', false, po.submitted_at
    FROM purchase_orders po
    JOIN suppliers s ON s.id = po.supplier_id
    LEFT JOIN users u ON u.id = po.submitted_by
    CROSS JOIN LATERAL (SELECT sum(l.unit_price * l.quantity_ordered) AS total
                        FROM purchase_order_lines l WHERE l.purchase_order_id = po.id) t
    WHERE po.status = 'PENDING_APPROVAL';

    -- stock_after = cumul chronologique des entrées (+) et sorties (−) du produit
    INSERT INTO stock_movements (product_id, type, quantity, stock_after, reason, created_by, created_at)
    SELECT m.product_id, m.type, m.quantity,
           sum(CASE WHEN m.type = 'IN' THEN m.quantity ELSE -m.quantity END)
               OVER (PARTITION BY m.product_id ORDER BY m.local_at),
           -- Même motif que ReceptionService pour une réception
           coalesce(m.reason, 'Réception du bon ' || o.reference),
           m.created_by,
           -- Heure locale de Bruxelles reconvertie en instant absolu (TIMESTAMPTZ) pour le stockage
           m.local_at AT TIME ZONE 'Europe/Brussels'
    FROM demo_moves m
    LEFT JOIN demo_orders o ON o.order_key = m.order_key
    ORDER BY m.local_at, m.product_id;

    -- ---------------------------------------------------------------------------------------------
    -- 12. Contrôle final : la construction garantit ces égalités ; on les vérifie quand même.
    --     En cas d'écart, l'exception annule TOUT le script (Flyway s'arrête avec ce message).
    -- ---------------------------------------------------------------------------------------------
    SELECT count(*) INTO v_errors
    FROM products p
    WHERE p.current_stock <> (SELECT coalesce(sum(CASE WHEN m.type = 'IN' THEN m.quantity ELSE -m.quantity END), 0)
                              FROM stock_movements m WHERE m.product_id = p.id);
    IF v_errors > 0 THEN
        RAISE EXCEPTION 'Seed incohérent : % produit(s) dont les mouvements ne donnent pas le stock actuel', v_errors;
    END IF;

    SELECT count(*) INTO v_errors
    FROM purchase_order_lines l
    JOIN purchase_orders po ON po.id = l.purchase_order_id
    WHERE l.quantity_received <> (SELECT coalesce(sum(m.quantity), 0) FROM stock_movements m
                                  WHERE m.product_id = l.product_id AND m.reason = 'Réception du bon ' || po.reference);
    IF v_errors > 0 THEN
        RAISE EXCEPTION 'Seed incohérent : % ligne(s) de bon dont la quantité reçue ne correspond pas aux réceptions', v_errors;
    END IF;

    -- Le bon à approuver n'illustre la règle que s'il dépasse le seuil par défaut (500 €) : un changement
    -- de prix ou de quantité dans ce fichier qui le ferait passer sous le seuil est détecté ici.
    SELECT sum(l.unit_price * l.quantity_ordered) INTO v_pending_total
    FROM purchase_order_lines l
    JOIN purchase_orders po ON po.id = l.purchase_order_id
    WHERE po.status = 'PENDING_APPROVAL';
    IF v_pending_total IS NULL OR v_pending_total <= 500
       OR NOT EXISTS (SELECT 1 FROM notifications WHERE type = 'APPROVAL_REQUESTED' AND target_role = 'RESPONSABLE') THEN
        RAISE EXCEPTION 'Seed incohérent : bon à approuver absent, sans notification ou sous le seuil de 500 € (montant : %)',
            v_pending_total;
    END IF;

    RAISE NOTICE 'Données de démonstration chargées : % bons de commande, % mouvements de stock.',
        v_order_count, (SELECT count(*) FROM stock_movements);
END
$demo$;

DROP FUNCTION pg_temp.demo_alea(text);
