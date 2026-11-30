# ADR 0004 — Choix des modèles et bascule par configuration

- Statut : accepté (étape 8)
- Voir : `docs/architecture/assistant-ia.md` §1, §9, §10

## Contexte

Le projet embarque les deux starters Spring AI 2.0.1 (Anthropic et Google GenAI). Le fournisseur doit se
choisir par `AI_PROVIDER` sans toucher au code, et l'application doit fonctionner sans clé (démo, tests).
Le modèle Claude visé, `claude-opus-5-5`, refuse (400) `temperature`, `top_p`, `top_k` et un `tool_choice`
forcé ; sa réflexion n'est pas désactivable (l'effort est le seul réglage) ; il peut terminer par
`stop_reason = "refusal"`.

## Décision

- **Bascule** : `spring.ai.model.chat=${AI_PROVIDER:anthropic}` (`anthropic` ou `google-genai`) ; une seule
  `ChatModel` est créée. Le code n'utilise que l'API commune (`ChatClient`, `@Tool`) : aucun code propre à un fournisseur.
- **Modèles** : `spring.ai.anthropic.chat.model=${ANTHROPIC_MODEL:claude-opus-5-5}` ;
  `spring.ai.google.genai.chat.model=${GEMINI_MODEL:gemini-3.5-flash}` (présent dans Spring AI 2.0.1, gestion des
  signatures de réflexion nécessaires à l'appel d'outils, rapide et peu coûteux ; repli `gemini-3.5-flash-lite`, `gemini-2.5-flash` n'étant plus ouvert aux nouveaux comptes).
- **Paramètres Claude** : vérifié dans `AnthropicChatModel.createRequest` (2.0.1) — température, top_p, top_k et
  `tool_choice` ne sont envoyés que s'ils sont renseignés. On ne les renseigne jamais (ni propriétés, ni code).
  Effort non envoyé (défaut serveur `medium`). `max-tokens` porté à 8192 car la réflexion consomme ce budget.
- **Refus** : `finishReason` lu par `AiClient` ; `refusal` (Claude) ou `SAFETY`, `PROHIBITED_CONTENT`… (Gemini)
  → HTTP 422 avec un message clair. Le repli serveur `fallbacks` (API bêta) n'est pas exposé par Spring AI 2.0.1 :
  pas de repli automatique.
- **Sans clé** : `AiStatus` considère l'IA non configurée si la clé du fournisseur actif vaut `not-set` ou est
  vide, ou si le fournisseur est inconnu ; l'assistant renvoie 503 « assistant non configuré », sans appel réseau.
  La clé par défaut reste `not-set` (une clé vide empêche le démarrage côté Gemini).

## Alternatives écartées

- **Un seul starter** : perd la possibilité de démontrer les deux fournisseurs.
- **Options propres à chaque fournisseur dans le code** (effort, cache) : plus de réglages, mais du code à
  maintenir par fournisseur ; gardé comme amélioration ciblée si la latence l'exige.

## Conséquences

- Changer de fournisseur ou de modèle = modifier `.env` puis redémarrer. Le `.env` étant lu comme fichier de
  propriétés, une variable laissée **vide** vaut la chaîne vide (pas la valeur par défaut) : les clés valent
  `not-set` et les lignes `ANTHROPIC_MODEL` / `GEMINI_MODEL` restent commentées tant qu'on garde le modèle par défaut.
- Le code reste commun aux deux fournisseurs, y compris pour lire la réponse : `AiClient` écarte les blocs de
  réflexion que Spring AI renvoie comme des `Generation` séparées chez Claude (métadonnée `signature` ou `data`)
  et recolle les morceaux de texte (Gemini peut découper une réponse).
- Les tests tournent sans clé ni réseau (`ChatModel` simulé) ; la qualité réelle des réponses et la validité des
  noms de modèles se vérifient en recette avec une vraie clé.
- Une mise à jour de Spring AI doit revérifier que la température et `tool_choice` ne sont toujours pas envoyés par défaut.
