package be.makerhub.ai;

/**
 * Réponse du modèle, une fois vérifiée par AiClient (ni refus, ni réponse vide).
 *
 * @param text      texte de la réponse (Markdown restreint)
 * @param truncated réponse coupée parce que la limite de jetons (max-tokens) a été atteinte
 * @param provider  fournisseur qui a répondu : le fournisseur effectif au moment de l'appel
 * @param model     modèle qui a répondu (ex. claude-opus-5-5)
 * @param cost      jetons consommés et coût estimé de l'appel (AiCost.UNKNOWN si le fournisseur ne les donne pas)
 */
public record AiAnswer(String text, boolean truncated, AiProvider provider, String model, AiCost cost) {
}
