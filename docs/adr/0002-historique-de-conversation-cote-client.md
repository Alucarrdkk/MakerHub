# ADR 0002 — Historique de conversation géré côté client

- Statut : accepté (étape 8)
- Voir : `docs/architecture/assistant-ia.md` §5

## Contexte

Une question de suivi (« et chez l'autre fournisseur ? ») n'a de sens qu'avec les messages précédents.
Spring AI 2.0.1 propose une mémoire côté serveur (`ChatMemory`, `MessageChatMemoryAdvisor`), dont
l'implémentation automatique est `MessageWindowChatMemory` sur un dépôt **en mémoire** : perdue au
redémarrage, propre à une instance, à purger soi-même. Une version persistante demanderait une table et une
politique de nettoyage. L'API MakerHub est par ailleurs sans état (JWT, aucune session).

## Décision

- Le **front** garde la conversation (signal dans `AssistantStore`) et envoie à chaque question les
  **10 derniers messages** (5 échanges terminés), texte seul, 4 000 caractères au plus chacun ; la question
  fait 2 000 caractères au plus.
- Le serveur valide la forme (alternance `USER` / `ASSISTANT` commençant par `USER`) et **ne stocke rien**.
- Les résultats d'outils ne sont pas conservés : le modèle rappelle un outil quand il a besoin d'un chiffre.

## Alternatives écartées

- **`ChatMemory` en mémoire** : conversation perdue au redémarrage, identifiant de conversation à gérer,
  fuite mémoire possible sans purge.
- **`ChatMemory` en base** : nouvelle table et nettoyage pour un besoin de démonstration (YAGNI).

## Conséquences

- Aucune table, aucun état serveur : l'API reste sans état, comme le reste de l'application.
- Données toujours fraîches (pas de chiffre ancien rejoué depuis la mémoire).
- La conversation disparaît au rechargement de la page ou à la déconnexion (acceptable).
- L'utilisateur peut falsifier « ses » messages d'assistant : sans gain, puisque les outils et les règles
  sont les mêmes pour tous et qu'aucun droit ne dépend de l'historique.
- La taille du contexte est bornée côté serveur (validation), donc le coût d'une question aussi.
