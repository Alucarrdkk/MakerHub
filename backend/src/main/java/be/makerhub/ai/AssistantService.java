package be.makerhub.ai;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Service;

import be.makerhub.ai.dto.AssistantChatMessage;
import be.makerhub.ai.dto.AssistantChatRequest;
import be.makerhub.ai.dto.AssistantChatResponse;
import be.makerhub.ai.dto.AssistantProviderStatus;
import be.makerhub.ai.dto.AssistantRole;
import be.makerhub.ai.dto.AssistantStatusResponse;
import be.makerhub.ai.tool.AssistantTools;
import be.makerhub.common.InvalidRequestException;
import be.makerhub.company.CompanyProfileService;
import be.makerhub.settings.AppSettingsService;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Assistant en langage naturel : vérifie la conversation reçue, ajoute les consignes et les outils,
 * appelle le modèle (AiClient) et assemble la réponse.
 *
 * Le serveur ne garde aucune conversation (ADR 0002) : le frontend renvoie les derniers échanges à chaque question.
 *
 * Volontairement SANS @Transactional : l'appel au modèle peut durer jusqu'à 90 s, on ne garde pas une connexion
 * à la base ouverte aussi longtemps. Chaque outil passe par un service qui ouvre sa propre transaction courte.
 */
@Service
public class AssistantService {

    static final String INVALID_HISTORY = "Historique de conversation invalide";

    private static final Logger log = LoggerFactory.getLogger(AssistantService.class);

    private final AiClient aiClient;
    private final AiStatus aiStatus;
    private final AssistantTools assistantTools;
    private final UserService userService;
    // Paramètres de gestion rappelés dans les consignes (seuil d'approbation, marge, couverture, coefficient),
    // et fournisseur d'IA effectif affiché par l'état de l'assistant
    private final AppSettingsService appSettingsService;
    // Nom de l'entreprise cliente, rappelé dans le contexte des consignes
    private final CompanyProfileService companyProfileService;
    private final Clock clock;

    public AssistantService(AiClient aiClient, AiStatus aiStatus, AssistantTools assistantTools,
                            UserService userService, AppSettingsService appSettingsService,
                            CompanyProfileService companyProfileService, Clock clock) {
        this.aiClient = aiClient;
        this.aiStatus = aiStatus;
        this.assistantTools = assistantTools;
        this.userService = userService;
        this.appSettingsService = appSettingsService;
        this.companyProfileService = companyProfileService;
        this.clock = clock;
    }

    /**
     * Fournisseur effectif (celui qui répondra) et état de chaque fournisseur : la page de l'assistant affiche
     * qui rédige les réponses, la page Paramètres propose les fournisseurs qui ont une clé.
     */
    public AssistantStatusResponse status() {
        List<AssistantProviderStatus> providers = aiStatus.providers().stream()
                .map(status -> new AssistantProviderStatus(status.provider().id(), status.provider().label(),
                        status.model(), status.configured()))
                .toList();
        Optional<AiProvider> effective = appSettingsService.effectiveAiProvider();
        return new AssistantStatusResponse(aiStatus.isConfigured(), aiStatus.idToDisplay(effective),
                aiStatus.modelToDisplay(effective), providers);
    }

    /**
     * Répond à une question. Les brouillons éventuellement préparés et les données consultées sont relevés
     * par les outils dans l'AssistantTurn de la question.
     *
     * @param username utilisateur connecté : nommé dans les consignes, auteur d'un brouillon préparé
     * @throws InvalidRequestException (400) si l'historique n'alterne pas utilisateur / assistant
     * @throws AiException             si le modèle n'a pas pu répondre (503, 422, 502, 504)
     */
    public AssistantChatResponse chat(AssistantChatRequest request, String username) {
        List<AssistantChatMessage> history = request.history() == null ? List.of() : request.history();
        requireWellFormed(history);
        User user = userService.getByUsername(username);
        AssistantTurn turn = new AssistantTurn(username, user.getRole());
        String systemPrompt = AssistantPrompts.systemPrompt(LocalDate.now(clock), clock.getZone(),
                companyProfileService.current().name(), user.getFullName(), user.getRole(),
                appSettingsService.current());
        try {
            AiAnswer answer = aiClient.generate(new AiPrompt(AiFeature.ASSISTANT, systemPrompt, toMessages(history),
                    request.message(), assistantTools, Map.of(AssistantTurn.CONTEXT_KEY, turn), username));
            AiCost cost = answer.cost();
            return new AssistantChatResponse(answer.text(), turn.draftOrders(), turn.sources(), answer.truncated(),
                    answer.provider().id(), answer.model(), cost.inputTokens(), cost.outputTokens(),
                    cost.estimatedUsd());
        } finally {
            // Libellés des outils seulement, jamais leurs résultats ni le texte échangé
            log.info("Assistant : utilisateur={}, outils appelés={}, brouillons préparés={}",
                    username, turn.sources(), turn.draftOrders().size());
        }
    }

    /**
     * Forme attendue : échanges terminés, donc un nombre pair de messages alternant USER, ASSISTANT, USER…
     * Ainsi la conversation envoyée au modèle alterne bien les rôles et se termine par la nouvelle question.
     */
    private static void requireWellFormed(List<AssistantChatMessage> history) {
        if (history.size() % 2 != 0) {
            throw new InvalidRequestException(INVALID_HISTORY);
        }
        for (int index = 0; index < history.size(); index++) {
            AssistantRole expected = index % 2 == 0 ? AssistantRole.USER : AssistantRole.ASSISTANT;
            if (history.get(index).role() != expected) {
                throw new InvalidRequestException(INVALID_HISTORY);
            }
        }
    }

    /** Texte seul : les résultats d'outils ne sont pas rejoués, le modèle rappelle un outil s'il a besoin d'un chiffre. */
    private static List<Message> toMessages(List<AssistantChatMessage> history) {
        return history.stream()
                .<Message>map(message -> message.role() == AssistantRole.USER
                        ? new UserMessage(message.content())
                        : new AssistantMessage(message.content()))
                .toList();
    }
}
