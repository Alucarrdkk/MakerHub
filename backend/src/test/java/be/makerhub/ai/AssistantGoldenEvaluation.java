package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

import be.makerhub.IntegrationTest;
import be.makerhub.ai.dto.AssistantChatRequest;
import be.makerhub.ai.dto.AssistantChatResponse;
import be.makerhub.settings.AppSettingsService;

/**
 * Évaluation de l'assistant avec un VRAI modèle, sur le jeu de référence (golden dataset) : chaque cas pose sa
 * question sur les données de démonstration et sa réponse est notée par GoldenChecker. Le rapport est écrit dans
 * target/golden-report.md ; la campagne échoue si le score passe sous le seuil (90 % par défaut).
 *
 * À la demande seulement (appels payants, réseau) : désactivée sans -Dgolden=true, les tests habituels restent
 * sans clé ni réseau. Lancement depuis backend/ :
 *   ./mvnw test -Dtest=AssistantGoldenEvaluation -Dgolden=true
 * Réglages : -Dgolden.provider=anthropic|google-genai, -Dgolden.model (Claude, défaut claude-haiku-5-5),
 * -Dgolden.gemini-model, -Dgolden.threshold=0.9.
 *
 * Les clés viennent du fichier .env (importé par application.yaml), jamais écrites ici ni affichées.
 * Chaque cas tourne dans sa propre transaction, annulée à la fin : un brouillon préparé par un cas ne change pas
 * la réponse du suivant. Pas de seuil « 100 % » : un LLM varie d'un appel à l'autre, un écart isolé est toléré.
 */
@EnabledIfSystemProperty(named = "golden", matches = "true")
@TestPropertySource(properties = {
        "spring.ai.anthropic.api-key=${ANTHROPIC_API_KEY:not-set}",
        "spring.ai.google.genai.api-key=${GEMINI_API_KEY:not-set}",
        "app.ai.default-provider=${golden.provider:" + AssistantGoldenEvaluation.DEFAULT_PROVIDER + "}",
        "spring.ai.anthropic.chat.model=${golden.model:claude-haiku-5-5}",
        "spring.ai.google.genai.chat.model=${golden.gemini-model:${GEMINI_MODEL:gemini-3.5-flash}}"})
class AssistantGoldenEvaluation extends IntegrationTest {

    static final String DEFAULT_PROVIDER = "anthropic";
    private static final Path REPORT = Path.of("target", "golden-report.md");
    private static final List<GoldenResult> RESULTS = new ArrayList<>();
    private static String provider = "?";
    private static String model = "?";

    @Autowired
    private AssistantService assistantService;

    @Autowired
    private AppSettingsService appSettingsService;

    static Stream<GoldenCase> cases() {
        return GoldenDataset.load().cases().stream();
    }

    /**
     * Sans la clé du fournisseur demandé, l'application se replie sur l'autre : la campagne mesurerait le mauvais
     * modèle et le paierait. Vérifié AVANT chaque appel : chaque cas échoue alors sans rien envoyer au modèle.
     */
    @BeforeEach
    void requireRequestedProvider() {
        String requested = System.getProperty("golden.provider", DEFAULT_PROVIDER);
        String effective = appSettingsService.effectiveAiProvider().map(AiProvider::id).orElse("aucun");
        assertThat(effective).as("fournisseur utilisé (la clé de %s est-elle dans .env ?)", requested)
                .isEqualTo(requested);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void ask(GoldenCase golden) {
        long start = System.currentTimeMillis();
        try {
            AssistantChatResponse response = assistantService.chat(
                    new AssistantChatRequest(golden.question(), null), golden.username());
            provider = response.provider();
            model = response.model();
            RESULTS.add(GoldenResult.of(golden, response, System.currentTimeMillis() - start));
        } catch (AiException error) {
            if (error.getFailure() == AiFailure.NOT_CONFIGURED) {
                throw error;
            }
            RESULTS.add(GoldenResult.error(golden, error, System.currentTimeMillis() - start));
        }
    }

    @AfterAll
    static void writeReportAndCheckScore() throws IOException {
        if (RESULTS.isEmpty()) {
            return;
        }
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, GoldenReport.toMarkdown(RESULTS, provider, model), StandardCharsets.UTF_8);
        double score = GoldenReport.score(RESULTS);
        double threshold = Double.parseDouble(System.getProperty("golden.threshold", "0.9"));
        System.out.printf("Jeu de référence : %d / %d réussis, rapport : %s%n",
                RESULTS.stream().filter(GoldenResult::passed).count(), RESULTS.size(), REPORT.toAbsolutePath());
        assertThat(score).as("score de l'assistant (détail dans %s)", REPORT).isGreaterThanOrEqualTo(threshold);
    }
}
