package be.makerhub.notification.dto;

/**
 * Résultat d'une vérification lancée à la demande : nombre de notifications créées
 * (0 si toutes les situations détectées avaient déjà une notification non lue).
 */
public record NotificationCheckResponse(int created) {
}
