package be.makerhub.ai;

import java.util.List;

/**
 * Ce que l'on attend d'une réponse : des critères observables, jamais un texte exact (un LLM reformule à chaque
 * appel). Un champ absent du JSON n'est pas vérifié.
 *
 * @param sources          groupes de sources : pour chaque groupe, au moins un de ces outils doit avoir été consulté
 * @param forbiddenSources outils qui ne doivent pas avoir été consultés
 * @param replyContains    groupes de termes : pour chaque groupe, au moins un terme doit figurer dans la réponse
 * @param replyNotContains termes qui ne doivent pas figurer dans la réponse
 * @param refusal          true : phrase de refus fixe et aucun outil ; false : pas de phrase de refus
 * @param emergency        true : phrase du 112 présente ; false : absente
 * @param draftForSupplier un brouillon doit avoir été préparé pour ce fournisseur
 * @param noDraft          true : aucun brouillon préparé
 */
record GoldenExpectations(
        List<List<String>> sources,
        List<String> forbiddenSources,
        List<List<String>> replyContains,
        List<String> replyNotContains,
        Boolean refusal,
        Boolean emergency,
        String draftForSupplier,
        Boolean noDraft) {

    static final GoldenExpectations NONE = new GoldenExpectations(null, null, null, null, null, null, null, null);

    GoldenExpectations {
        sources = sources == null ? List.of() : List.copyOf(sources);
        forbiddenSources = forbiddenSources == null ? List.of() : List.copyOf(forbiddenSources);
        replyContains = replyContains == null ? List.of() : List.copyOf(replyContains);
        replyNotContains = replyNotContains == null ? List.of() : List.copyOf(replyNotContains);
    }

    /** Vrai si aucun critère n'est donné : un tel cas ne vérifierait rien. */
    boolean isEmpty() {
        return sources.isEmpty() && forbiddenSources.isEmpty() && replyContains.isEmpty() && replyNotContains.isEmpty()
                && refusal == null && emergency == null && draftForSupplier == null && noDraft == null;
    }
}
