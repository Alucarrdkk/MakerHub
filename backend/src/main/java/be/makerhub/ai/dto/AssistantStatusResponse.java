package be.makerhub.ai.dto;

import java.util.List;

/**
 * État de l'assistant pour l'interface.
 *
 * @param configured au moins un fournisseur a une clé API : l'assistant peut répondre
 * @param provider   fournisseur effectif, qui rédige les réponses de l'assistant et les rapports : celui choisi par
 *                   le responsable dans les paramètres s'il a une clé, sinon celui par défaut (AI_PROVIDER, ou le
 *                   premier configuré) ; sans aucun fournisseur connu, valeur de AI_PROVIDER telle quelle
 * @param model      modèle du fournisseur effectif ; vide si AI_PROVIDER est inconnu et qu'aucune clé n'existe
 * @param providers  chaque fournisseur, Claude puis Gemini, pour les options du réglage dans la page Paramètres
 */
public record AssistantStatusResponse(boolean configured, String provider, String model,
                                      List<AssistantProviderStatus> providers) {
}
