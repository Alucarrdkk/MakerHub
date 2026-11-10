package be.makerhub.notification.dto;

/**
 * Un nombre de notifications : non lues (GET unread-count) ou qui viennent d'être marquées lues (POST read-all).
 * Un objet plutôt qu'un nombre seul : la réponse reste un JSON extensible ({@code {"count": 3}}).
 */
public record NotificationCountResponse(long count) {
}
