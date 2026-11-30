# ADR 0001 — L'IA passe par des outils métier, jamais par du SQL libre

- Statut : accepté (étape 8)
- Voir : `docs/architecture/assistant-ia.md` §3

## Contexte

L'assistant doit répondre à des questions sur le stock, les prévisions et les commandes, et pouvoir préparer
un bon de commande. Deux façons de lui donner accès aux données : le laisser écrire des requêtes SQL, ou lui
proposer une liste fermée d'outils (`@Tool` de Spring AI) qui appellent les services existants.
Les chiffres de MakerHub (consommation moyenne, date de rupture, statut, quantité proposée) sont calculés par
des règles précises (`ForecastCalculator`, `OrderQuantityCalculator`) que le modèle ne doit pas refaire.

## Décision

- Le modèle n'a accès qu'à **9 outils** définis dans `be.makerhub.ai.tool.AssistantTools`, qui appellent
  **uniquement les services** (aucun repository, aucune requête dans le paquet `ai`).
- 8 outils lisent ; **un seul écrit** : `prepareDraftOrder(supplierId)`, qui utilise le moteur de propositions
  existant restreint à un fournisseur (`OrderProposalService.generateProposalsForSupplier`). Le bon reste en
  `DRAFT` ; aucun outil ne valide, n'annule, ne supprime, ne réceptionne ni ne crée de mouvement de stock.
- Les outils renvoient des records compacts, bornés en taille, avec des nombres déjà calculés et arrondis
  pour l'affichage. Les consignes interdisent de donner un chiffre qui ne vient pas d'un outil.

## Alternatives écartées

- **SQL généré par le modèle** : risque d'écriture ou de lecture hors périmètre, résultats faux si le modèle
  refait les calculs autrement que les règles du projet, difficile à tester et à défendre.
- **Envoyer toute la base dans le contexte** : coûteux, vite obsolète, et le modèle recalculerait.

## Conséquences

- Les réponses utilisent exactement les mêmes chiffres que les pages Prévisions et Bons de commande.
- Une injection d'instructions cachée dans une donnée (nom de produit, motif) ne peut au pire que créer un
  brouillon, visible et supprimable, jamais validé.
- Toute nouvelle capacité de l'assistant = un nouvel outil, relu et testé (tests sur les vrais services).
- Quelques méthodes de lecture sont ajoutées aux services propriétaires (recherche de fournisseur, aperçu des
  propositions, bon par référence…), réutilisables par le reste de l'application.
