-- Étape 8 : rapports hebdomadaires rédigés par l'assistant IA.
-- Un rapport par semaine, identifiée par son lundi. Il est généré automatiquement le lundi à 7 h
-- (SCHEDULED) ou à la demande depuis la page Rapports (MANUAL). Une régénération REMPLACE le contenu
-- de la ligne existante : on ne garde pas d'historique des versions d'une même semaine.
-- Pas de données de démonstration : le rapport se génère pendant la démo.

CREATE TABLE weekly_reports (
    id               BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Lundi de la semaine couverte : une seule ligne par semaine.
    -- L'index créé par la contrainte UNIQUE sert aussi au tri « plus récente en premier » de la liste.
    week_start       DATE          NOT NULL
        CONSTRAINT uq_weekly_reports_week_start UNIQUE
        -- ISODOW : 1 = lundi … 7 = dimanche (norme ISO, indépendante des réglages régionaux)
        CONSTRAINT ck_weekly_reports_week_start_monday CHECK (EXTRACT(ISODOW FROM week_start) = 1),
    -- Texte du rapport en Markdown, produit par le LLM. La borne haute protège la base
    -- (et l'affichage) contre une réponse anormalement longue ; un rapport vide est refusé.
    content          TEXT          NOT NULL
        CONSTRAINT ck_weekly_reports_content_length CHECK (char_length(content) BETWEEN 1 AND 20000),
    -- SCHEDULED : tâche planifiée du lundi ; MANUAL : bouton « Générer » d'un utilisateur
    generation_mode  VARCHAR(20)   NOT NULL
        CONSTRAINT ck_weekly_reports_generation_mode CHECK (generation_mode IN ('SCHEDULED', 'MANUAL')),
    -- Utilisateur qui a demandé la génération (mode MANUAL uniquement).
    -- ON DELETE SET NULL : supprimer un compte ne doit pas faire disparaître les rapports de l'atelier.
    generated_by     BIGINT
        CONSTRAINT fk_weekly_reports_generated_by REFERENCES users (id) ON DELETE SET NULL,
    generated_at     TIMESTAMPTZ   NOT NULL DEFAULT now(),
    -- Traçabilité : quel fournisseur de LLM (anthropic ou google-genai) et quel modèle ont rédigé le texte
    ai_provider      VARCHAR(30)   NOT NULL,
    ai_model         VARCHAR(100)  NOT NULL,

    -- Un rapport automatique n'a jamais d'auteur. Un rapport manuel a normalement un auteur,
    -- mais celui-ci peut devenir null si le compte est supprimé (ON DELETE SET NULL ci-dessus).
    CONSTRAINT ck_weekly_reports_generated_by
        CHECK (generation_mode = 'MANUAL' OR generated_by IS NULL)
);

-- Pas d'index sur generated_by : la table ne contient qu'une ligne par semaine (une cinquantaine par an),
-- la mise à null lors de la suppression d'un compte reste instantanée sans index.
