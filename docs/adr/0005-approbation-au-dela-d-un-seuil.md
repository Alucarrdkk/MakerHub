# ADR 0005 — Validation par le responsable au-delà d'un seuil de montant

- Statut : accepté (étape 8b)
- Voir : `docs/architecture/approbation-des-bons.md` §2, §7, §8

## Contexte

Jusqu'à l'étape 8, les deux rôles avaient les mêmes droits sur les bons de commande et les fournisseurs : le
rôle `RESPONSABLE` ne servait qu'à gérer les comptes. Dans un petit atelier, le magasinier passe la plupart des
commandes seul (consommables, visserie, petits montants) : lui imposer une validation systématique le
ralentirait sans rien apporter. En revanche, une grosse dépense ou un changement dans la liste des fournisseurs
engage l'atelier : c'est le rôle du responsable. La **séparation des tâches** attendue est donc ciblée : celui
qui prépare une grosse commande ne doit pas pouvoir l'envoyer seul.

## Décision

- Un **seuil de montant** (500,00 € par défaut, propriété `app.orders.approval-threshold`, variable
  `ORDER_APPROVAL_THRESHOLD`) sépare deux circuits :
  - total ≤ seuil : le magasinier **valide** lui-même, comme avant ;
  - total > seuil : le magasinier **soumet** le bon (nouveau statut `PENDING_APPROVAL`, plus modifiable) ;
    un responsable l'**approuve** (→ `VALIDATED`) ou le **refuse** avec un motif obligatoire (→ `DRAFT`, motif
    conservé et affiché). Le magasinier peut retirer sa demande avant la décision.
- Le **responsable valide directement** un bon au-delà du seuil : pour lui, valider = approuver. La validation
  enregistre toujours son auteur (`validated_by`).
- Sont aussi réservés au responsable : **annuler** un bon validé et **créer, modifier, supprimer** un
  fournisseur (le magasinier les consulte).
- Les droits sont **vérifiés par le serveur** : règles de route dans `SecurityConfig` (comme `/api/users/**`),
  et règle dépendant du montant dans l'entité `PurchaseOrder` (403 avec un message français). L'écran ne fait
  que masquer les boutons inutiles.
- Les notifications de ce circuit sont **ciblées par rôle** (colonne `target_role`) : sinon la demande
  d'approbation, partagée, pourrait être marquée lue par le magasinier avant que le responsable ne la voie.
- L'assistant IA reste limité à la lecture et aux brouillons : il ne soumet, n'approuve, ne refuse ni n'annule.

## Alternatives écartées

- **Toute commande validée par le responsable** : contrôle maximal, mais goulot d'étranglement pour des
  commandes de quelques euros ; irréaliste pour un atelier.
- **Aucun contrôle (statu quo)** : le rôle responsable n'aurait aucun sens métier en dehors des comptes.
- **Le responsable passe aussi par « à approuver »** (quatre yeux pour tous) : sans un second approbateur, il
  s'approuverait lui-même ; pure cérémonie dans une structure à un responsable.
- **Basculer automatiquement en « à approuver »** quand le magasinier clique sur « Valider » : moins de boutons,
  mais une même action aurait deux effets selon le montant ; deux actions explicites sont plus claires à
  l'écran, dans l'API et pour les règles de l'assistant.
- **Droits par annotations (`@PreAuthorize`)** : équivalent, mais disperserait les règles de rôle alors que la
  convention du projet les regroupe dans `SecurityConfig`.
- **Notifications par utilisateur (`user_id`)** : plus fin, mais inutile pour une équipe de deux ou trois
  personnes ; le ciblage par rôle suffit et garde les notifications existantes inchangées.

## Conséquences

- Un statut, six colonnes (`submitted_at/by`, `validated_by`, `rejected_at/by`, `rejection_reason`) et une
  colonne de notification (migration V8). Aucune copie du montant : les prix sont figés sur les lignes et un bon
  à approuver n'est plus modifiable, donc le montant approuvé est le montant soumis.
- Les propositions automatiques ignorent aussi les produits d'un bon à approuver (pas de double commande).
- Le magasinier reste autonome sous le seuil ; le responsable voit un compteur « Bons à approuver » et une
  notification dédiée.
- Des tests existants changent de compte (annulation et gestion des fournisseurs en responsable).
- Le seuil s'applique **par bon** : la création manuelle d'un second bon pour un fournisseur qui a déjà un bon en
  préparation (brouillon ou à approuver) est refusée (409), pour empêcher le découpage d'une grosse commande en
  petits bons validés sans approbation. La génération des propositions peut, elle, ajouter un brouillon à côté
  d'un bon à approuver (besoin calculé, soumis lui aussi au seuil). Limite assumée : deux bons **validés** à
  quelques jours d'écart pour le même fournisseur restent possibles (cumul par fournisseur non contrôlé), choix
  raisonnable pour un petit atelier.
- Limite assumée : pas de contrôle croisé sur les bons du responsable lui-même ; à revoir s'il y a un jour
  plusieurs responsables (exiger un approbateur différent de l'auteur).
