-- Étape 10 (suite) : le fournisseur d'IA devient un paramètre de gestion, choisi par le responsable.
-- Il sert à toute l'application : réponses de l'assistant et rapport hebdomadaire. Le magasinier ne choisit plus
-- de modèle à chaque question : envoyer les données de l'entreprise à un fournisseur, et payer ce fournisseur,
-- est une décision de gestion, comme le seuil d'approbation.
--
-- NULL = pas encore choisi : l'application garde le fournisseur par défaut de la configuration (AI_PROVIDER),
-- donc aucun changement de comportement à la mise à jour. Les clés API restent dans .env : ce sont des secrets,
-- jamais stockés en base.
ALTER TABLE app_settings
    ADD COLUMN ai_provider VARCHAR(20)
        CONSTRAINT ck_app_settings_ai_provider CHECK (ai_provider IN ('anthropic', 'google-genai'));
