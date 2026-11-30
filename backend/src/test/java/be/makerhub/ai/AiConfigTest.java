package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.execution.ToolExecutionException;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;

/**
 * Ce que le modèle reçoit quand un outil échoue : TOUJOURS un objet JSON {"error": "…"} (Gemini relit chaque
 * résultat d'outil comme du JSON), avec le message français d'une erreur attendue, ou un message neutre.
 */
class AiConfigTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();
    private final ToolExecutionExceptionProcessor processor = new AiConfig().toolExecutionExceptionProcessor(jsonMapper);

    @Test
    void notFound_isReturnedAsJsonWithItsFrenchMessage() {
        String result = processor.process(failure(new ResourceNotFoundException("Produit introuvable (id 99)")));

        assertThat(parse(result)).containsExactly(Map.entry("error", "Produit introuvable (id 99)"));
    }

    @Test
    void businessRuleAndInvalidArgument_keepTheirMessage() {
        assertThat(parse(processor.process(failure(new BusinessRuleException("Seul un brouillon est modifiable")))))
                .containsEntry("error", "Seul un brouillon est modifiable");
        assertThat(parse(processor.process(failure(new IllegalArgumentException("Texte trop court")))))
                .containsEntry("error", "Texte trop court");
    }

    /** Guillemets, accents et retours à la ligne d'un message : le JSON reste valide. */
    @Test
    void messageWithQuotesAndAccents_staysValidJson() {
        String message = "Bon « BC-2026-0001 » introuvable : \"référence\"\nà vérifier";

        String result = processor.process(failure(new ResourceNotFoundException(message)));

        assertThat(parse(result)).containsEntry("error", message);
    }

    /** Erreur imprévue : aucun détail technique (requête SQL, pile…) n'est montré au modèle. */
    @Test
    void unexpectedError_returnsANeutralMessage() {
        String result = processor.process(failure(new IllegalStateException("SQL error: relation products ...")));

        assertThat(parse(result)).containsExactly(Map.entry("error", AiConfig.UNEXPECTED_TOOL_ERROR));
        assertThat(result).doesNotContain("SQL");
    }

    /**
     * Échéance globale dépassée : le thread de la question est interrompu. L'erreur qui en résulte dans un outil
     * est relancée (la question s'arrête) au lieu d'être renvoyée au modèle comme une erreur d'outil.
     */
    @Test
    void interruptedThread_rethrowsInsteadOfAnsweringTheModel() {
        ToolExecutionException exception = failure(new IllegalStateException("requête annulée"));
        Thread.currentThread().interrupt();
        try {
            assertThatThrownBy(() -> processor.process(exception)).isSameAs(exception);
        } finally {
            // Ne pas laisser l'indicateur levé pour les tests suivants
            Thread.interrupted();
        }
    }

    @Test
    void interruptionInTheCauses_rethrowsInsteadOfAnsweringTheModel() {
        ToolExecutionException exception =
                failure(new IllegalStateException("requête annulée", new InterruptedException()));

        assertThatThrownBy(() -> processor.process(exception)).isSameAs(exception);
    }

    private static ToolExecutionException failure(Throwable cause) {
        ToolDefinition definition = ToolDefinition.builder()
                .name("getProductDetail").description("Détail d'un produit").inputSchema("{}").build();
        return new ToolExecutionException(definition, cause);
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parse(String json) {
        return jsonMapper.readValue(json, Map.class);
    }
}
