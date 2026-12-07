-- Étape 10 : paramètres de gestion réglables par un responsable depuis l'interface (page « Paramètres »).
-- Jusqu'ici, le seuil d'approbation venait de la configuration du backend (ORDER_APPROVAL_THRESHOLD) et les
-- trois autres valeurs étaient des constantes Java. Elles vivent désormais ici, seule source de vérité :
-- un changement s'applique immédiatement, sans redémarrage, à toutes les actions qui suivent.
--
-- Une table à UNE SEULE ligne (id = 1) plutôt qu'une table « clé / valeur » : chaque paramètre a sa colonne,
-- donc son vrai type (montant, entier, coefficient) et ses bornes contrôlées par la base elle-même.

CREATE TABLE app_settings (
    -- Toujours 1 : la contrainte empêche une deuxième ligne de paramètres
    id                        SMALLINT      PRIMARY KEY DEFAULT 1
        CONSTRAINT ck_app_settings_single_row CHECK (id = 1),

    -- Montant total (euros, hors taxes) au-delà duquel un bon doit être approuvé par un responsable.
    -- 0 = tout bon non vide doit être approuvé.
    approval_threshold        NUMERIC(12, 2) NOT NULL
        CONSTRAINT ck_app_settings_approval_threshold CHECK (approval_threshold BETWEEN 0 AND 1000000),

    -- Marge ajoutée au délai fournisseur pour le statut « À commander » : on commande N jours AVANT la limite.
    order_margin_days         INTEGER       NOT NULL
        CONSTRAINT ck_app_settings_order_margin_days CHECK (order_margin_days BETWEEN 0 AND 60),

    -- Jours de consommation que la commande doit couvrir après sa livraison (taille des quantités proposées).
    coverage_days             INTEGER       NOT NULL
        CONSTRAINT ck_app_settings_coverage_days CHECK (coverage_days BETWEEN 1 AND 180),

    -- Consommation des 7 derniers jours au-delà de ce coefficient × la moyenne sur 30 jours = hausse inhabituelle.
    -- Strictement supérieur à 1 : à 1, la moindre variation serait signalée.
    unusual_consumption_ratio NUMERIC(3, 2) NOT NULL
        CONSTRAINT ck_app_settings_unusual_consumption_ratio CHECK (unusual_consumption_ratio BETWEEN 1.10 AND 5.00),

    -- Dernière modification (NULL tant que les valeurs d'origine n'ont jamais été changées).
    -- ON DELETE SET NULL : supprimer le compte ne supprime pas les paramètres, même choix que created_by (V4).
    updated_at                TIMESTAMPTZ,
    updated_by                BIGINT
        CONSTRAINT fk_app_settings_updated_by REFERENCES users (id) ON DELETE SET NULL
);

-- Valeurs d'origine : celles des étapes précédentes, donc aucun changement de comportement à la mise à jour.
INSERT INTO app_settings (id, approval_threshold, order_margin_days, coverage_days, unusual_consumption_ratio)
VALUES (1, 500.00, 7, 14, 1.50);
