package be.makerhub.ai;

/**
 * État d'un fournisseur d'IA tel qu'il est lu au démarrage.
 *
 * @param provider   le fournisseur
 * @param model      modèle configuré pour ce fournisseur (ANTHROPIC_MODEL ou GEMINI_MODEL)
 * @param configured vrai si sa clé API est renseignée (ni vide, ni « not-set ») : il peut être appelé
 */
public record AiProviderStatus(AiProvider provider, String model, boolean configured) {
}
