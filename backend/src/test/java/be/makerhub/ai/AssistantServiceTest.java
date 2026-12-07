package be.makerhub.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;

import be.makerhub.ai.dto.AssistantChatMessage;
import be.makerhub.ai.dto.AssistantChatRequest;
import be.makerhub.ai.dto.AssistantChatResponse;
import be.makerhub.ai.dto.AssistantProviderStatus;
import be.makerhub.ai.dto.AssistantRole;
import be.makerhub.ai.dto.AssistantStatusResponse;
import be.makerhub.ai.tool.AssistantTools;
import be.makerhub.common.InvalidRequestException;
import be.makerhub.settings.AppSettingsService;
import be.makerhub.settings.SettingsTestData;
import be.makerhub.order.PurchaseOrderStatus;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.user.Role;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Tests unitaires d'AssistantService : forme de l'historique, conversation envoyée au modèle, consignes
 * et assemblage de la réponse (AiClient simulé).
 */
@ExtendWith(MockitoExtension.class)
class AssistantServiceTest {

    /** Lundi 30 novembre 2026, 10 h à Bruxelles. */
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T09:00:00Z"), ZoneId.of("Europe/Brussels"));

    @Mock
    private AiClient aiClient;

    @Mock
    private AssistantTools assistantTools;

    @Mock
    private UserService userService;

    @Mock
    private AppSettingsService appSettingsService;

    private AssistantService assistantService;

    @BeforeEach
    void setUp() {
        AiStatus status = new AiStatus("anthropic", "test-key", "claude-opus-5-5", "not-set", "gemini-3.5-flash-lite");
        assistantService = new AssistantService(aiClient, status, assistantTools, userService, appSettingsService,
                CLOCK);
        // lenient : seules les questions envoyées au modèle lisent les paramètres (pas le statut ni un historique refusé)
        lenient().when(appSettingsService.current()).thenReturn(SettingsTestData.DEFAULT_SETTINGS);
    }

    /** Fournisseur par défaut, puis chaque fournisseur dans l'ordre fixe (Claude, Gemini) avec son état. */
    @Test
    void status_reflectsTheConfiguration() {
        assertThat(assistantService.status()).isEqualTo(new AssistantStatusResponse(true, "anthropic",
                "claude-opus-5-5", List.of(
                        new AssistantProviderStatus("anthropic", "Claude", "claude-opus-5-5", true),
                        new AssistantProviderStatus("google-genai", "Gemini", "gemini-3.5-flash-lite", false))));
    }

    // ---------- Choix du fournisseur ----------

    @Test
    void chat_withoutProvider_letsAiClientUseTheDefaultOne() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        givenAnswer("Réponse", false);

        assistantService.chat(new AssistantChatRequest("Bonjour", null, null), "magasinier");

        assertThat(sentPrompt().provider()).isNull();
    }

    /** Le fournisseur choisi est transmis ; la réponse indique celui qui a réellement répondu, et son modèle. */
    @Test
    void chat_withProvider_sendsItAndReturnsTheProviderAndModelThatAnswered() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        when(aiClient.generate(any()))
                .thenReturn(new AiAnswer("Réponse", false, AiProvider.GOOGLE_GEN_AI, "gemini-3.5-flash-lite"));

        AssistantChatResponse response =
                assistantService.chat(new AssistantChatRequest("Bonjour", null, "google-genai"), "magasinier");

        assertThat(sentPrompt().provider()).isEqualTo(AiProvider.GOOGLE_GEN_AI);
        assertThat(response.provider()).isEqualTo("google-genai");
        assertThat(response.model()).isEqualTo("gemini-3.5-flash-lite");
    }

    @Test
    void chat_withUnknownProvider_isRejectedWithoutCallingTheModel() {
        assertThatThrownBy(() -> assistantService.chat(new AssistantChatRequest("Bonjour", null, "openai"),
                "magasinier"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Fournisseur d'IA inconnu : « openai » (valeurs possibles : anthropic, google-genai)");
        verifyNoInteractions(aiClient);
    }

    // ---------- Forme de l'historique ----------

    @Test
    void chat_withOddHistory_isRejectedWithoutCallingTheModel() {
        assertInvalidHistory(List.of(user("Q1")));
    }

    @Test
    void chat_withHistoryStartingWithAssistant_isRejected() {
        assertInvalidHistory(List.of(assistant("R0"), user("Q1")));
    }

    @Test
    void chat_withTwoUserMessagesInARow_isRejected() {
        assertInvalidHistory(List.of(user("Q1"), assistant("R1"), user("Q2"), user("Q3")));
    }

    @Test
    void chat_withTwoAssistantMessagesInARow_isRejected() {
        assertInvalidHistory(List.of(user("Q1"), assistant("R1"), assistant("R2"), assistant("R3")));
    }

    // ---------- Conversation envoyée ----------

    @Test
    void chat_withoutHistory_sendsOnlyTheQuestion() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        givenAnswer("Réponse", false);

        assistantService.chat(new AssistantChatRequest("Comment va le stock ?", null, null), "magasinier");

        AiPrompt prompt = sentPrompt();
        assertThat(prompt.history()).isEmpty();
        assertThat(prompt.userMessage()).isEqualTo("Comment va le stock ?");
    }

    @Test
    void chat_convertsHistoryRolesInOrderAndPutsTheQuestionLast() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        givenAnswer("Réponse", false);
        List<AssistantChatMessage> history = List.of(user("Q1"), assistant("R1"), user("Q2"), assistant("R2"));

        assistantService.chat(new AssistantChatRequest("Q3", history, null), "magasinier");

        AiPrompt prompt = sentPrompt();
        assertThat(prompt.history()).extracting(Message::getClass)
                .containsExactly(UserMessage.class, AssistantMessage.class, UserMessage.class, AssistantMessage.class);
        assertThat(prompt.history()).extracting(Message::getText).containsExactly("Q1", "R1", "Q2", "R2");
        assertThat(prompt.userMessage()).isEqualTo("Q3");
        // Les outils de l'assistant sont proposés ; l'utilisateur est transmis pour le journal
        assertThat(prompt.tools()).isSameAs(assistantTools);
        assertThat(prompt.username()).isEqualTo("magasinier");
    }

    @Test
    void chat_buildsTheSystemPromptWithTodayAndTheConnectedUser() {
        givenUser("responsable", "Rita Responsable", Role.RESPONSABLE);
        givenAnswer("Réponse", false);

        assistantService.chat(new AssistantChatRequest("Bonjour", List.of(), null), "responsable");

        assertThat(sentPrompt().systemPrompt())
                .contains("Nous sommes le lundi 30/11/2026 (fuseau Europe/Brussels)")
                .contains("Utilisateur connecté : Rita Responsable (responsable)")
                // Seuil lu dans la configuration (via PurchaseOrderService), jamais écrit dans les consignes
                .contains("Seuil d'approbation des bons de commande : 500,00");
    }

    /** L'utilisateur qui deviendra l'auteur d'un brouillon passe par le toolContext, que le modèle ne voit pas. */
    @Test
    void chat_putsAFreshTurnForTheUserInTheToolContext() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        givenAnswer("Réponse", false);

        assistantService.chat(new AssistantChatRequest("Bonjour", null, null), "magasinier");

        Object turn = sentPrompt().toolContext().get(AssistantTurn.CONTEXT_KEY);
        assertThat(turn).isInstanceOfSatisfying(AssistantTurn.class, assistantTurn -> {
            assertThat(assistantTurn.username()).isEqualTo("magasinier");
            // Rôle transmis aux outils : les compteurs de notifications dépendent du rôle connecté
            assertThat(assistantTurn.role()).isEqualTo(Role.MAGASINIER);
            assertThat(assistantTurn.sources()).isEmpty();
        });
    }

    // ---------- Réponse ----------

    /** Brouillons et sources viennent de ce que les outils ont noté dans l'AssistantTurn, pas du texte du modèle. */
    @Test
    void chat_returnsTextTruncationAndWhatTheToolsRecorded() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        PurchaseOrderSummary draft = new PurchaseOrderSummary(12L, "BC-2026-0012", 3L, "Visserie Express",
                PurchaseOrderStatus.DRAFT, Instant.parse("2026-11-30T09:00:00Z"), null, null, false, 2,
                new BigDecimal("84.50"), null);
        when(aiClient.generate(any())).thenAnswer(invocation -> {
            AiPrompt prompt = invocation.getArgument(0);
            AssistantTurn turn = (AssistantTurn) prompt.toolContext().get(AssistantTurn.CONTEXT_KEY);
            // Ce que feraient les outils pendant la boucle : sources (une seule fois chacune) et brouillon
            turn.addSource("Produits à commander");
            turn.addSource("Préparation d'un brouillon");
            turn.addSource("Produits à commander");
            turn.addDraftOrder(draft);
            return new AiAnswer("Brouillon prêt (voir BC-2099-9999)", true, AiProvider.ANTHROPIC, "claude-opus-5-5");
        });

        AssistantChatResponse response =
                assistantService.chat(new AssistantChatRequest("Prépare un bon", null, null), "magasinier");

        assertThat(response.reply()).isEqualTo("Brouillon prêt (voir BC-2099-9999)");
        assertThat(response.truncated()).isTrue();
        assertThat(response.sources()).containsExactly("Produits à commander", "Préparation d'un brouillon");
        // Seul le brouillon réellement préparé est renvoyé, pas la référence citée par le modèle
        assertThat(response.draftOrders()).containsExactly(draft);
        assertThat(response.provider()).isEqualTo("anthropic");
        assertThat(response.model()).isEqualTo("claude-opus-5-5");
    }

    @Test
    void chat_whenTheModelFails_propagatesTheAiException() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        when(aiClient.generate(any())).thenThrow(new AiException(AiFailure.REFUSED));

        assertThatThrownBy(() -> assistantService.chat(new AssistantChatRequest("?", null, null), "magasinier"))
                .isInstanceOfSatisfying(AiException.class,
                        exception -> assertThat(exception.getFailure()).isEqualTo(AiFailure.REFUSED));
    }

    // ---------- Outils ----------

    private void assertInvalidHistory(List<AssistantChatMessage> history) {
        assertThatThrownBy(() -> assistantService.chat(new AssistantChatRequest("Question", history, null),
                "magasinier"))
                .isInstanceOf(InvalidRequestException.class)
                .hasMessage("Historique de conversation invalide");
        verifyNoInteractions(aiClient);
    }

    private void givenUser(String username, String fullName, Role role) {
        when(userService.getByUsername(username)).thenReturn(new User(username, "hash", fullName, role));
    }

    private void givenAnswer(String text, boolean truncated) {
        when(aiClient.generate(any()))
                .thenReturn(new AiAnswer(text, truncated, AiProvider.ANTHROPIC, "claude-opus-5-5"));
    }

    private AiPrompt sentPrompt() {
        ArgumentCaptor<AiPrompt> captor = ArgumentCaptor.forClass(AiPrompt.class);
        verify(aiClient).generate(captor.capture());
        return captor.getValue();
    }

    private static AssistantChatMessage user(String content) {
        return new AssistantChatMessage(AssistantRole.USER, content);
    }

    private static AssistantChatMessage assistant(String content) {
        return new AssistantChatMessage(AssistantRole.ASSISTANT, content);
    }
}
