# ADR 0003 — Données du rapport hebdomadaire calculées en Java, rédaction par le modèle

- Statut : accepté (étape 8)
- Voir : `docs/architecture/assistant-ia.md` §6

## Contexte

Le rapport hebdomadaire présente le bilan de la semaine écoulée et les prévisions de la suivante (ruptures
attendues, commandes à passer). On pourrait laisser le modèle collecter lui-même les données avec les outils
de l'assistant, mais le résultat dépendrait de ses choix d'appels, varierait d'une génération à l'autre et
serait difficile à tester. Le rapport est aussi produit automatiquement, sans personne pour le relire sur le moment.

## Décision

- `WeeklyReportFactsService` calcule **tous les chiffres** en Java à partir des services existants
  (mouvements de la semaine, bons validés, retards, ruptures, prévisions, aperçu des propositions),
  dans un record `WeeklyReportFacts` borné en taille.
- Ce record est envoyé en JSON au modèle, **sans outil** : il ne peut que rédiger, selon une structure imposée,
  en Markdown restreint.
- Le texte est stocké dans `weekly_reports` (une ligne par semaine : `week_start` unique), avec le mode
  (`SCHEDULED` / `MANUAL`), l'auteur, la date, le fournisseur et le modèle utilisés.
- Génération le lundi à 7 h (fuseau de l'atelier, ignorée si déjà faite ou si l'IA n'est pas configurée) et à la
  demande (remplace le rapport de la semaine). L'appel au modèle se fait hors transaction.

## Alternatives écartées

- **Le modèle appelle les outils** : chiffres non garantis, coût et durée plus élevés, tests fragiles.
- **Rapport entièrement en Java (gabarit)** : fiable mais sans la synthèse rédigée demandée par le cahier
  des charges ; reste une variante possible pour fonctionner sans clé (point ouvert).

## Conséquences

- Les chiffres du rapport sont testables sans IA (horloge fixe, données maîtrisées) et identiques à ceux des
  autres pages ; le test du rapport vérifie que ces chiffres figurent dans le message envoyé au modèle.
- Le modèle peut encore mal reformuler : le rapport porte la mention « Rédigé par l'IA à partir des chiffres
  calculés par MakerHub ».
- Sans clé, aucun rapport n'est généré (message clair, HTTP 503) ; l'historique reste consultable.
