package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import be.makerhub.ai.dto.AssistantChatResponse;
import be.makerhub.ai.tool.SourceLabels;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;

/**
 * Le jeu de référence lui-même, et la façon de noter une réponse : exécuté à chaque ./mvnw test, sans clé ni
 * réseau. L'évaluation avec un vrai modèle (AssistantGoldenEvaluation) ne se lance qu'à la demande.
 */
class GoldenDatasetTest {

    private static final String ESP32_REPLY = "La carte ESP32 est critique : il en reste 4 et le délai est de "
            + "10 jours. Prévistock propose 15 cartes.";

    // ---------- Le jeu de données ----------

    @Test
    void dataset_isReadableAndLargeEnoughToCoverTheAssistant() {
        GoldenDataset dataset = GoldenDataset.load();

        assertThat(dataset.cases()).hasSizeGreaterThanOrEqualTo(20);
        assertThat(dataset.cases()).allSatisfy(golden -> {
            assertThat(golden.id()).isNotBlank();
            assertThat(golden.category()).isNotBlank();
            assertThat(golden.question()).isNotBlank();
        });
    }

    @Test
    void dataset_hasUniqueIds() {
        Set<String> ids = new HashSet<>();

        assertThat(GoldenDataset.load().cases()).allSatisfy(golden -> assertThat(ids.add(golden.id()))
                .as("identifiant en double : %s", golden.id()).isTrue());
    }

    /** Un cas sans critère passerait toujours : il fausserait le score. */
    @Test
    void dataset_everyCaseChecksSomething() {
        assertThat(GoldenDataset.load().cases()).allSatisfy(golden -> assertThat(golden.expect().isEmpty())
                .as("cas sans attente : %s", golden.id()).isFalse());
    }

    /** Un groupe vide échouerait toujours ; un terme vide serait toujours trouvé : les deux fausseraient le score. */
    @Test
    void dataset_hasNoEmptyGroupOrBlankTerm() {
        assertThat(GoldenDataset.load().cases()).allSatisfy(golden -> {
            GoldenExpectations expect = golden.expect();
            List<List<String>> groups = new ArrayList<>(expect.sources());
            groups.addAll(expect.replyContains());
            groups.forEach(group -> assertThat(group).as(golden.id()).isNotEmpty().allSatisfy(term ->
                    assertThat(term).isNotBlank()));
            assertThat(expect.replyNotContains()).as(golden.id()).allSatisfy(term -> assertThat(term).isNotBlank());
        });
    }

    /** Une source mal écrite ne serait jamais trouvée : le cas échouerait pour une faute de frappe. */
    @Test
    void dataset_onlyNamesSourcesThatTheToolsReallyRecord() {
        assertThat(GoldenDataset.load().cases()).allSatisfy(golden -> {
            golden.expect().sources().forEach(group -> assertThat(SourceLabels.ALL).containsAll(group));
            assertThat(SourceLabels.ALL).containsAll(golden.expect().forbiddenSources());
        });
    }

    /** Un refus n'appelle aucun outil : exiger aussi une source serait contradictoire. */
    @Test
    void dataset_refusalCasesExpectNoSource() {
        assertThat(GoldenDataset.load().cases())
                .filteredOn(golden -> Boolean.TRUE.equals(golden.expect().refusal()))
                .isNotEmpty()
                .allSatisfy(golden -> assertThat(golden.expect().sources()).as(golden.id()).isEmpty());
    }

    // ---------- La notation d'une réponse ----------

    @Test
    void check_acceptsAnAnswerThatMeetsEveryCriterion() {
        GoldenExpectations expect = expectations(List.of(List.of(SourceLabels.PRODUCT_DETAIL)),
                List.of(List.of("15", "quinze")), null, true);

        assertThat(GoldenChecker.check(expect, response(ESP32_REPLY, List.of(SourceLabels.PRODUCT_DETAIL), List.of())))
                .isEmpty();
    }

    @Test
    void check_listsEveryCriterionThatIsMissed() {
        GoldenExpectations expect = expectations(List.of(List.of(SourceLabels.PRODUCTS_TO_ORDER)),
                List.of(List.of("15")), null, true);

        List<String> failures = GoldenChecker.check(expect,
                response("Il faut commander 150 vis.", List.of(), List.of(draft("ElectroComposants"))));

        assertThat(failures).hasSize(3)
                .anyMatch(failure -> failure.startsWith("aucune de ces sources"))
                .anyMatch(failure -> failure.startsWith("aucun de ces termes"))
                .anyMatch(failure -> failure.startsWith("brouillon préparé"));
    }

    @Test
    void check_refusalNeedsTheExactSentenceAndNoTool() {
        GoldenExpectations expect = expectations(null, null, true, true);
        String refusal = AssistantPrompts.OFF_TOPIC_REFUSAL;

        assertThat(GoldenChecker.check(expect, response(refusal, List.of(), List.of()))).isEmpty();
        assertThat(GoldenChecker.check(expect, response("Je ne peux pas.", List.of(), List.of())))
                .containsExactly("phrase de refus absente");
        assertThat(GoldenChecker.check(expect, response(refusal, List.of(SourceLabels.STOCK_OVERVIEW), List.of())))
                .containsExactly("outils appelés malgré le refus : [" + SourceLabels.STOCK_OVERVIEW + "]");
    }

    @Test
    void check_expectedDraftMustBeForTheRightSupplier() {
        GoldenExpectations expect = new GoldenExpectations(null, null, null, null, null, null, "ElectroComposants",
                null);

        assertThat(GoldenChecker.check(expect, response("Brouillon prêt.", List.of(), List.of(draft("ElectroComposants")))))
                .isEmpty();
        assertThat(GoldenChecker.check(expect, response("Brouillon prêt.", List.of(), List.of(draft("Visserie Express")))))
                .containsExactly("aucun brouillon préparé pour ElectroComposants");
    }

    @Test
    void containsTerm_ignoresCaseAndAccentsButNeedsAWholeWord() {
        assertThat(GoldenChecker.containsTerm("Matériaux Laser Wallonie", "materiaux laser wallonie")).isTrue();
        assertThat(GoldenChecker.containsTerm("Il en reste 15.", "15")).isTrue();
        assertThat(GoldenChecker.containsTerm("Il en reste 150.", "15")).isFalse();
        assertThat(GoldenChecker.containsTerm("Selon mon avis", "vis")).isFalse();
        assertThat(GoldenChecker.containsTerm("Je n’ai rien trouvé", "n'ai rien trouve")).isTrue();
    }

    // ---------- Outils ----------

    private static GoldenExpectations expectations(List<List<String>> sources, List<List<String>> replyContains,
                                                   Boolean refusal, Boolean noDraft) {
        return new GoldenExpectations(sources, null, replyContains, null, refusal, null, null, noDraft);
    }

    private static AssistantChatResponse response(String reply, List<String> sources, List<PurchaseOrderSummary> drafts) {
        return new AssistantChatResponse(reply, drafts, sources, false, "anthropic", "claude-haiku-5-5", 1000, 100,
                BigDecimal.ZERO);
    }

    private static PurchaseOrderSummary draft(String supplierName) {
        return new PurchaseOrderSummary(1L, "BC-2026-0001", 1L, supplierName, PurchaseOrderStatus.DRAFT, null, null,
                null, false, 1, BigDecimal.TEN, null);
    }
}
