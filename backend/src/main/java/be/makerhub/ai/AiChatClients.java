package be.makerhub.ai;

import java.util.Map;
import java.util.Optional;

import org.springframework.ai.chat.client.ChatClient;

/**
 * Un ChatClient par fournisseur dont Spring AI a créé le modèle (Claude et Gemini existent en même temps).
 * Construit par AiConfig, qui sait comment brancher Spring AI ; utilisé par AiClient, qui prend celui du
 * fournisseur effectif (choisi par le responsable, voir AppSettingsService.effectiveAiProvider).
 */
public class AiChatClients {

    private final Map<AiProvider, ChatClient> clients;

    public AiChatClients(Map<AiProvider, ChatClient> clients) {
        this.clients = Map.copyOf(clients);
    }

    /** Client du fournisseur ; vide si Spring AI n'a pas créé son modèle. */
    public Optional<ChatClient> forProvider(AiProvider provider) {
        return Optional.ofNullable(clients.get(provider));
    }
}
