-- Étape 6 : réception des livraisons. Nouveau statut CLOSED (« soldé ») pour les bons de commande.
-- Un bon partiellement reçu dont le reste ne sera jamais livré est soldé : sans ce statut, son reliquat
-- compterait indéfiniment comme « déjà en commande » dans les propositions, et le bon resterait « en retard ».
-- Pas de nouvelle table : l'historique des réceptions est porté par les mouvements de stock (motif, auteur, date).

-- Une contrainte CHECK ne se modifie pas : on la supprime puis on la recrée, sous le même nom, avec la
-- nouvelle valeur. Les deux instructions s'exécutent dans la même transaction (Flyway + PostgreSQL) :
-- la table n'est jamais sans contrôle de statut.
ALTER TABLE purchase_orders DROP CONSTRAINT ck_purchase_orders_status;

ALTER TABLE purchase_orders ADD CONSTRAINT ck_purchase_orders_status
    CHECK (status IN ('DRAFT', 'VALIDATED', 'PARTIALLY_RECEIVED', 'RECEIVED', 'CANCELLED', 'CLOSED'));

-- La contrainte ck_purchase_orders_validation_dates (V4) reste inchangée et s'applique aussi à CLOSED :
-- un bon soldé a forcément été validé, ses dates de validation et de livraison prévue sont donc connues.
