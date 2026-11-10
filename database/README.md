# Base de données

Tout ce qui concerne PostgreSQL se trouve dans ce dossier.

| Dossier | Contenu |
|---|---|
| `migrations/` | Scripts qui créent le **schéma** (tables, contraintes, index). Nommés `V1__description.sql`, `V2__...` |
| `seed/` | **Données de démonstration** (comptes, fournisseurs, produits, historique de stock) |

## Fonctionnement

Rien à exécuter à la main : au démarrage du backend, **Flyway** lit ces scripts et applique
ceux qui n'ont pas encore été joués (il garde l'historique dans la table `flyway_schema_history`).

Règle : on ne modifie jamais un script `V…` déjà appliqué, on en ajoute un nouveau.
