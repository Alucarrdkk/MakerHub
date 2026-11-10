-- Données de démonstration (migration Flyway répétable : rejouée à chaque modification du fichier).
-- Le script doit donc être idempotent : ON CONFLICT DO NOTHING évite les doublons
-- et ne réécrit pas un compte déjà présent.

-- Comptes de démo. gen_salt('bf', 10) produit un hash BCrypt de coût 10,
-- le même format que BCryptPasswordEncoder côté Spring.
INSERT INTO users (username, password_hash, full_name, role)
VALUES
    ('magasinier',  crypt('magasinier123',  gen_salt('bf', 10)), 'Marc Magasinier',  'MAGASINIER'),
    ('responsable', crypt('responsable123', gen_salt('bf', 10)), 'Rita Responsable', 'RESPONSABLE')
ON CONFLICT (username) DO NOTHING;
