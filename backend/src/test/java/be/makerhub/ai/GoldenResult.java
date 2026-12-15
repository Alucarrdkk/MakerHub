package be.makerhub.ai;

import java.math.BigDecimal;
import java.util.List;

import be.makerhub.ai.dto.AssistantChatResponse;

/**
 * Résultat d'un cas du jeu de référence : critères ratés (vide = réussi), ce que l'assistant a fait et ce que la
 * question a coûté. Une erreur du modèle (trop d'étapes, délai…) compte comme un échec, avec son message.
 */
record GoldenResult(
        GoldenCase golden,
        List<String> failures,
        String reply,
        List<String> sources,
        Integer inputTokens,
        Integer outputTokens,
        BigDecimal estimatedCostUsd,
        long durationMs) {

    static GoldenResult of(GoldenCase golden, AssistantChatResponse response, long durationMs) {
        return new GoldenResult(golden, GoldenChecker.check(golden.expect(), response), response.reply(),
                response.sources(), response.inputTokens(), response.outputTokens(), response.estimatedCostUsd(),
                durationMs);
    }

    static GoldenResult error(GoldenCase golden, AiException error, long durationMs) {
        return new GoldenResult(golden, List.of("erreur " + error.getFailure() + " : " + error.getMessage()), "",
                List.of(), null, null, null, durationMs);
    }

    boolean passed() {
        return failures.isEmpty();
    }
}
