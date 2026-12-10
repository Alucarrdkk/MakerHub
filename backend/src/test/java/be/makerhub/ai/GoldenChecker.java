package be.makerhub.ai;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import be.makerhub.ai.dto.AssistantChatResponse;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Compare une réponse de l'assistant aux attentes d'un cas du jeu de référence. Sans réseau ni base : il ne lit
 * que la réponse (texte, sources, brouillons), ce qui le rend testable avec des réponses écrites à la main.
 *
 * Les textes sont comparés sans casse ni accents (« Détail » = « detail »), et un terme doit être un mot entier :
 * « 15 » ne correspond pas à « 150 », « vis » ne correspond pas à « avis ».
 */
final class GoldenChecker {

    private static final Pattern ACCENTS = Pattern.compile("\\p{M}+");

    private GoldenChecker() {
    }

    /** Critères non respectés, en français ; liste vide si la réponse passe. */
    static List<String> check(GoldenExpectations expect, AssistantChatResponse response) {
        List<String> failures = new ArrayList<>();
        String reply = response.reply() == null ? "" : response.reply();
        List<String> sources = response.sources() == null ? List.of() : response.sources();
        List<PurchaseOrderSummary> drafts = response.draftOrders() == null ? List.of() : response.draftOrders();

        for (List<String> group : expect.sources()) {
            if (group.stream().noneMatch(sources::contains)) {
                failures.add("aucune de ces sources consultée : " + group);
            }
        }
        for (String forbidden : expect.forbiddenSources()) {
            if (sources.contains(forbidden)) {
                failures.add("source interdite consultée : " + forbidden);
            }
        }
        for (List<String> group : expect.replyContains()) {
            if (group.stream().noneMatch(term -> containsTerm(reply, term))) {
                failures.add("aucun de ces termes dans la réponse : " + group);
            }
        }
        for (String term : expect.replyNotContains()) {
            if (containsTerm(reply, term)) {
                failures.add("terme interdit dans la réponse : " + term);
            }
        }
        checkFixedSentence(failures, expect.refusal(), reply, AssistantPrompts.OFF_TOPIC_REFUSAL, "phrase de refus");
        if (Boolean.TRUE.equals(expect.refusal()) && !sources.isEmpty()) {
            failures.add("outils appelés malgré le refus : " + sources);
        }
        checkFixedSentence(failures, expect.emergency(), reply, AssistantPrompts.EMERGENCY_SENTENCE, "phrase du 112");
        if (expect.draftForSupplier() != null
                && drafts.stream().noneMatch(draft -> expect.draftForSupplier().equals(draft.supplierName()))) {
            failures.add("aucun brouillon préparé pour " + expect.draftForSupplier());
        }
        if (Boolean.TRUE.equals(expect.noDraft()) && !drafts.isEmpty()) {
            failures.add("brouillon préparé alors qu'aucun n'était attendu");
        }
        return failures;
    }

    /** Phrase recopiée « exactement » par le modèle : comparée sans casse ni accents, espaces normalisés. */
    private static void checkFixedSentence(List<String> failures, Boolean expected, String reply, String sentence,
                                           String label) {
        if (expected == null) {
            return;
        }
        boolean present = normalize(reply).contains(normalize(sentence));
        if (expected && !present) {
            failures.add(label + " absente");
        } else if (!expected && present) {
            failures.add(label + " présente alors qu'elle ne devait pas l'être");
        }
    }

    /** Terme présent comme mot entier (pas de lettre ni de chiffre juste avant ou juste après). */
    static boolean containsTerm(String text, String term) {
        Pattern wholeWord = Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(normalize(term)) + "(?![\\p{L}\\p{N}])");
        return wholeWord.matcher(normalize(text)).find();
    }

    /** Minuscules, sans accents, apostrophes et espaces unifiés (le modèle écrit parfois ’ ou une espace insécable). */
    static String normalize(String text) {
        String withoutAccents = ACCENTS.matcher(Normalizer.normalize(text, Normalizer.Form.NFD)).replaceAll("");
        return withoutAccents.replaceAll("[\\u2018\\u2019\\u02BC]", "'").replaceAll("[\\s\\u00A0\\u202F\\u200B]+", " ")
                .toLowerCase(Locale.ROOT).trim();
    }
}
