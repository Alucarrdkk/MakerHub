package be.makerhub.ai;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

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
import be.makerhub.order.PurchaseOrderService;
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
    // Seuil d'approbation des bons, rappelé dans les consignes (lu dans la configuration par ce service)
    private final PurchaseOrderService purchaseOrderService;
    private final Clock clock;

    public AssistantService(AiClient aiClient, AiStatus aiStatus, AssistantTools assistantTools,
                            UserService userService, PurchaseOrderService purchaseOrderService, Clock clock) {
        this.aiClient = aiClient;
        this.aiStatus = aiStatus;
        this.assistantTools = assistantTools;
        this.userService = userService;
        this.purchaseOrderService = purchaseOrderService;
        this.clock = clock;
    }

    /** Fournisseur par défaut et état de chaque fournisseur, pour le sélecteur de la page de l'assistant. */
    public AssistantStatusResponse status() {
        List<AssistantProviderStatus> providers = aiStatus.providers().stream()
                .map(status -> new AssistantProviderStatus(status.provider().id(), status.provider().label(),
                        status.model(), status.configured()))
                .toList();
        return new AssistantStatusResponse(aiStatus.isConfigured(), aiStatus.defaultProviderId(),
                aiStatus.defaultModel(), providers);
    }

    /**
     * Répond à une question. Les brouillons éventuellement préparés et les données consultées sont relevés
     * par les outils dans l'AssistantTurn de la question.
     *
     * @param username utilisateur connecté : nommé dans les consignes, auteur d'un brouillon préparé
     * @throws InvalidRequestException (400) si l'historique n'alterne pas utilisateur / assistant, ou si le
     *                                 fournisseur demandé est inconnu
     * @throws AiException             si le modèle n'a pas pu répondre (503, 422, 502, 504)
     */
    public AssistantChatResponse chat(AssistantChatRequest request, String username) {
        List<AssistantChatMessage> history = request.history() == null ? List.of() : request.history();
        requireWellFormed(history);
        AiProvider provider = requestedProvider(request.provider());
        User user = userService.getByUsername(username);
        AssistantTurn turn = new AssistantTurn(username, user.getRole());
        String systemPrompt = AssistantPrompts.systemPrompt(LocalDate.now(clock), clock.getZone(),
                user.getFullName(), user.getRole(), purchaseOrderService.approvalThreshold());
        try {
            AiAnswer answer = aiClient.generate(new AiPrompt(systemPrompt, toMessages(history), request.message(),
                    assistantTools, Map.of(AssistantTurn.CONTEXT_KEY, turn), username, provider));
            return new AssistantChatResponse(answer.text(), turn.draftOrders(), turn.sources(), answer.truncated(),
                    answer.provider().id(), answer.model());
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

    /** Fournisseur choisi sur la page de l'assistant ; null = fournisseur par défaut (décidé par AiClient). */
    private static AiProvider requestedProvider(String providerId) {
        if (providerId == null) {
            return null;
        }
        return AiProvider.fromId(providerId).orElseThrow(() -> new InvalidRequestException(
                "Fournisseur d'IA inconnu : « " + providerId + " » (valeurs possibles : "
                        + AiProvider.acceptedIds() + ")"));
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
