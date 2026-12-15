-- Étape 19 : historique des appels à l'IA, pour que le responsable suive ce qu'elle coûte.
-- Une ligne par appel (question à l'assistant ou rapport hebdomadaire), y compris les appels en échec :
-- ils peuvent avoir consommé des jetons. Les totaux sont calculés à partir de ces lignes, jamais stockés.
-- La question et la réponse ne sont PAS enregistrées : on suit une dépense, pas ce que les employés demandent.

CREATE TABLE ai_usage (
    id                 BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    created_at         TIMESTAMPTZ   NOT NULL DEFAULT now(),
    -- Auteur de l'appel ; null pour le rapport automatique du lundi.
    -- ON DELETE SET NULL : supprimer un compte ne doit pas effacer une dépense.
    user_id            BIGINT
        CONSTRAINT fk_ai_usage_user REFERENCES users (id) ON DELETE SET NULL,
    feature            VARCHAR(20)   NOT NULL
        CONSTRAINT ck_ai_usage_feature CHECK (feature IN ('ASSISTANT', 'WEEKLY_REPORT')),
    -- Fournisseur (anthropic ou google-genai) et modèle qui ont été appelés
    ai_provider        VARCHAR(30)   NOT NULL,
    ai_model           VARCHAR(100)  NOT NULL,
    -- Null si le fournisseur n'a pas indiqué les jetons (échec, délai dépassé)
    input_tokens       INT
        CONSTRAINT ck_ai_usage_input_tokens CHECK (input_tokens >= 0),
    output_tokens      INT
        CONSTRAINT ck_ai_usage_output_tokens CHECK (output_tokens >= 0),
    -- Coût estimé en dollars, FIGÉ au moment de l'appel (comme le prix d'une ligne de bon) : un changement de
    -- tarif ne modifie pas le passé. Null = coût inconnu (jetons inconnus ou modèle sans prix), à ne pas
    -- confondre avec 0. Six décimales : une question coûte environ un millième de dollar.
    estimated_cost_usd NUMERIC(12, 6)
        CONSTRAINT ck_ai_usage_estimated_cost CHECK (estimated_cost_usd >= 0),
    -- Issue de l'appel : OK, TRUNCATED, ou la raison de l'échec (REFUSED, TIMEOUT…)
    outcome            VARCHAR(20)   NOT NULL
);

-- Les totaux portent toujours sur une période
CREATE INDEX idx_ai_usage_created_at ON ai_usage (created_at);
