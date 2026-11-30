package be.makerhub.ai;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import be.makerhub.IntegrationTest;

/**
 * Socle des tests d'intégration avec une IA « configurée », sans clé réelle ni réseau :
 * - une fausse clé rend l'IA configurée (AiStatus) ;
 * - le ChatModel de Spring AI est remplacé par un bean simulé, branché sur un ScriptedChatModel : le reste de
 *   la chaîne est le vrai (ChatClient, ToolCallingAdvisor et ses limites, outils, services, base).
 *
 * Toutes les classes qui en héritent partagent le même contexte Spring (et la même base de test).
 */
@TestPropertySource(properties = "spring.ai.anthropic.api-key=test-key")
public abstract class AiIntegrationTest extends IntegrationTest {

    @MockitoBean
    protected ChatModel chatModel;

    /** Script du modèle pour le test en cours ; vide au départ (tout appel non prévu échoue). */
    protected ScriptedChatModel model;

    @BeforeEach
    void installScriptedModel() {
        model = ScriptedChatModel.install(chatModel);
    }
}
