package be.makerhub.ai.dto;

import java.util.List;

/**
 * État de l'assistant pour l'interface.
 *
 * @param configured au moins un fournisseur a une clé API : l'assistant peut répondre
 * @param provider   fournisseur par défaut (utilisé si l'utilisateur n'en choisit pas, et pour le rapport) ;
 *                   s'il n'y en a aucun de configuré, valeur de AI_PROVIDER telle quelle
 * @param model      modèle du fournisseur par défaut ; vide si AI_PROVIDER est inconnu
 * @param providers  chaque fournisseur, Claude puis Gemini, pour le sélecteur de la page de l'assistant
 */
public record AssistantStatusResponse(boolean configured, String provider, String model,
                                      List<AssistantProviderStatus> providers) {
}
