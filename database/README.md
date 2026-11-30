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

## Données de démonstration (`seed/R__demo_data.sql`)

Migration **répétable** : Flyway la rejoue chaque fois que le fichier change.

- Les comptes `magasinier` / `magasinier123` et `responsable` / `responsable123` sont toujours insérés
  (sans doublon).
- L'atelier de démonstration (5 fournisseurs, 26 produits, environ 320 bons de commande et 6 700 mouvements
  de stock depuis le 1er janvier de l'année N-2) n'est chargé **que dans une base vide** (aucun produit).
  Un rejeu ne duplique rien, et une base déjà utilisée n'est jamais modifiée.
- Une base créée avec une version précédente du seed doit donc être **recréée** pour recevoir ce jeu :

  ```bash
  docker compose down -v
  docker compose up --build
  ```

- L'historique est daté par rapport au jour de création de la base : recréer la base avant une démonstration.

Principe de la simulation (détaillé en tête du fichier) : on part du stock actuel de chaque produit et on
**remonte le temps** jour par jour. Les sorties sont calculées d'avance (saison, croissance de l'atelier,
aléa déterministe tiré de `md5`) ; quand le stock reconstitué contient une commande entière au-dessus d'un
« point bas » proche du seuil, une livraison est enregistrée ce jour-là, avec son bon de commande. Le reste au
premier jour devient l'« Inventaire initial ». Les 30 derniers jours suivent un profil fixe conçu pour la
démonstration (rupture, produit critique, produits à commander, hausses inhabituelles).
