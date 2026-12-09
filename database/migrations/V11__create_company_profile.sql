-- Étape 12 : fiche de l'entreprise cliente, saisie par un responsable depuis l'interface.
-- Jusqu'ici, le PDF des bons de commande présentait « MakerHub » comme émetteur : or MakerHub est le nom du
-- LOGICIEL, pas celui de l'entreprise qui commande. Le nom et les coordonnées de l'entreprise vivent désormais ici,
-- lus par le PDF des bons (bandeau, carte « Émetteur ») et par les consignes de l'assistant IA.
--
-- Une table à UNE SEULE ligne (id = 1), sur le modèle de app_settings (V9) : une installation = une entreprise.

CREATE TABLE company_profile (
    -- Toujours 1 : la contrainte empêche une deuxième fiche d'entreprise
    id           SMALLINT     PRIMARY KEY DEFAULT 1
        CONSTRAINT ck_company_profile_single_row CHECK (id = 1),

    -- Seul champ obligatoire : il s'affiche en tête de chaque bon de commande. Jamais vide ni fait d'espaces.
    name         VARCHAR(120) NOT NULL
        CONSTRAINT ck_company_profile_name_not_blank CHECK (btrim(name) <> ''),

    -- Coordonnées facultatives (NULL = non renseignée) : seules celles qui sont saisies figurent sur le PDF
    address_line VARCHAR(200),
    postal_code  VARCHAR(20),
    city         VARCHAR(100),
    country      VARCHAR(100),
    -- Texte libre : le format d'un numéro de TVA dépend du pays (ex. « BE 0123.456.789 »)
    vat_number   VARCHAR(30),
    -- 254 caractères : longueur maximale d'une adresse e-mail utilisable (RFC 5321)
    email        VARCHAR(254),
    phone        VARCHAR(30),

    -- Dernière modification (NULL tant que la fiche d'origine n'a jamais été modifiée).
    -- ON DELETE SET NULL : supprimer le compte ne supprime pas la fiche, même choix que app_settings (V9).
    updated_at   TIMESTAMPTZ,
    updated_by   BIGINT
        CONSTRAINT fk_company_profile_updated_by REFERENCES users (id) ON DELETE SET NULL
);

-- Nom provisoire : tant qu'il n'est pas remplacé, l'application invite le responsable à compléter la fiche
-- (needsSetup dans GET /api/company). Les données de démonstration le remplacent par une entreprise fictive.
INSERT INTO company_profile (id, name)
VALUES (1, 'Mon entreprise');
