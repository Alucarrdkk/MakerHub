-- Étape 1 : comptes utilisateurs de l'application.

-- pgcrypto fournit crypt() et gen_salt(), utilisés par le seed pour hacher
-- les mots de passe de démo en BCrypt (format lu par BCryptPasswordEncoder).
CREATE EXTENSION IF NOT EXISTS pgcrypto;

CREATE TABLE users (
    id            BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    -- Identifiant de connexion, unique pour pouvoir retrouver le compte au login
    username      VARCHAR(50)  NOT NULL UNIQUE,
    -- On ne stocke jamais le mot de passe en clair, seulement son hash BCrypt (60 caractères)
    password_hash VARCHAR(100) NOT NULL,
    full_name     VARCHAR(100) NOT NULL,
    -- Le CHECK garantit qu'aucun rôle inconnu ne peut être enregistré, même hors application
    role          VARCHAR(20)  NOT NULL CHECK (role IN ('MAGASINIER', 'RESPONSABLE')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
