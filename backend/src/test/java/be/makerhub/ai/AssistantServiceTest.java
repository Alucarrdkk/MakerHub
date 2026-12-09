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
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;

import be.makerhub.ai.dto.AssistantChatMessage;
import be.makerhub.ai.dto.AssistantChatRequest;
import be.makerhub.ai.dto.AssistantChatResponse;
import be.makerhub.ai.dto.AssistantProviderStatus;
import be.makerhub.ai.dto.AssistantRole;
import be.makerhub.ai.dto.AssistantStatusResponse;
import be.makerhub.ai.tool.AssistantTools;
import be.makerhub.common.InvalidRequestException;
import be.makerhub.company.CompanyProfileService;
import be.makerhub.company.CompanyTestData;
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

    @Mock
    private CompanyProfileService companyProfileService;

    private AssistantService assistantService;

    @BeforeEach
    void setUp() {
        AiStatus status = new AiStatus("anthropic", "test-key", "claude-opus-5-5", "not-set", "gemini-3.5-flash-lite");
        assistantService = new AssistantService(aiClient, status, assistantTools, userService, appSettingsService,
                companyProfileService, CLOCK);
        // lenient : seules les questions envoyées au modèle lisent les paramètres (pas le statut ni un historique refusé)
        lenient().when(appSettingsService.current()).thenReturn(SettingsTestData.DEFAULT_SETTINGS);
        lenient().when(companyProfileService.current()).thenReturn(CompanyTestData.DEMO_COMPANY);
    }

    /** Fournisseur effectif (lu dans les paramètres), puis chaque fournisseur dans l'ordre fixe avec son état. */
    @Test
    void status_reflectsTheEffectiveProviderAndTheConfiguration() {
        when(appSettingsService.effectiveAiProvider()).thenReturn(Optional.of(AiProvider.ANTHROPIC));

        assertThat(assistantService.status()).isEqualTo(new AssistantStatusResponse(true, "anthropic",
                "claude-opus-5-5", List.of(
                        new AssistantProviderStatus("anthropic", "Claude", "claude-opus-5-5", true),
                        new AssistantProviderStatus("google-genai", "Gemini", "gemini-3.5-flash-lite", false))));
    }

    /** Le fournisseur affiché est celui des paramètres, avec SON modèle, pas celui par défaut de la configuration. */
    @Test
    void status_showsTheProviderChosenInTheSettings() {
        when(appSettingsService.effectiveAiProvider()).thenReturn(Optional.of(AiProvider.GOOGLE_GEN_AI));

        AssistantStatusResponse status = assistantService.status();

        assertThat(status.provider()).isEqualTo("google-genai");
        assertThat(status.model()).isEqualTo("gemini-3.5-flash-lite");
    }

    /** La réponse indique le fournisseur qui a réellement répondu (décidé par AiClient), son modèle et son coût. */
    @Test
    void chat_returnsTheProviderModelAndCostOfTheAnswer() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        when(aiClient.generate(any()))
                .thenReturn(new AiAnswer("Réponse", false, AiProvider.GOOGLE_GEN_AI, "gemini-3.5-flash-lite",
                        new AiCost(13_331, 876, new BigDecimal("0.006189"))));

        AssistantChatResponse response =
                assistantService.chat(new AssistantChatRequest("Bonjour", null), "magasinier");

        assertThat(response.provider()).isEqualTo("google-genai");
        assertThat(response.model()).isEqualTo("gemini-3.5-flash-lite");
        assertThat(response.inputTokens()).isEqualTo(13_331);
        assertThat(response.outputTokens()).isEqualTo(876);
        assertThat(response.estimatedCostUsd()).isEqualByComparingTo("0.006189");
    }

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

        assistantService.chat(new AssistantChatRequest("Comment va le stock ?", null), "magasinier");

        AiPrompt prompt = sentPrompt();
        assertThat(prompt.history()).isEmpty();
        assertThat(prompt.userMessage()).isEqualTo("Comment va le stock ?");
    }

    @Test
    void chat_convertsHistoryRolesInOrderAndPutsTheQuestionLast() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        givenAnswer("Réponse", false);
        List<AssistantChatMessage> history = List.of(user("Q1"), assistant("R1"), user("Q2"), assistant("R2"));

        assistantService.chat(new AssistantChatRequest("Q3", history), "magasinier");

        AiPrompt prompt = sentPrompt();
        assertThat(prompt.history()).extracting(Message::getMessageType)
                .containsExactly(MessageType.USER, MessageType.ASSISTANT, MessageType.USER, MessageType.ASSISTANT);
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

        assistantService.chat(new AssistantChatRequest("Bonjour", List.of()), "responsable");

        assertThat(sentPrompt().systemPrompt())
                .contains("Nous sommes le lundi 30/11/2026 (fuseau Europe/Brussels)")
                .contains("Utilisateur connecté : Rita Responsable (responsable)")
                // Nom de l'entreprise lu dans sa fiche
                .contains("- Entreprise : « Atelier Dupont ».")
                // Seuil lu dans la configuration (via PurchaseOrderService), jamais écrit dans les consignes
                .contains("Seuil d'approbation des bons de commande : 500,00");
    }

    /** L'utilisateur qui deviendra l'auteur d'un brouillon passe par le toolContext, que le modèle ne voit pas. */
    @Test
    void chat_putsAFreshTurnForTheUserInTheToolContext() {
        givenUser("magasinier", "Marc Magasinier", Role.MAGASINIER);
        givenAnswer("Réponse", false);

        assistantService.chat(new AssistantChatRequest("Bonjour", null), "magasinier");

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
            return new AiAnswer("Brouillon prêt (voir BC-2099-9999)", true, AiProvider.ANTHROPIC, "claude-opus-5-5",
                    AiCost.UNKNOWN);
        });

        AssistantChatResponse response =
                assistantService.chat(new AssistantChatRequest("Prépare un bon", null), "magasinier");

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

        assertThatThrownBy(() -> assistantService.chat(new AssistantChatRequest("?", null), "magasinier"))
                .isInstanceOfSatisfying(AiException.class,
                        exception -> assertThat(exception.getFailure()).isEqualTo(AiFailure.REFUSED));
    }

    // ---------- Outils ----------

    private void assertInvalidHistory(List<AssistantChatMessage> history) {
        assertThatThrownBy(() -> assistantService.chat(new AssistantChatRequest("Question", history),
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
                .thenReturn(new AiAnswer(text, truncated, AiProvider.ANTHROPIC, "claude-opus-5-5", AiCost.UNKNOWN));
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
