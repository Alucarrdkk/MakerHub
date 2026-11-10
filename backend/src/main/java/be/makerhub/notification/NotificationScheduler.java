package be.makerhub.notification;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Déclencheurs automatiques de la vérification des notifications. Aucune logique ici : chaque déclencheur
 * appelle simplement NotificationCheckService.checkNow().
 *
 * - Tous les jours (par défaut à 7 h, heure de l'atelier) : les ruptures prévues et les retards évoluent
 *   avec la date, même si personne ne touche au stock.
 * - Au démarrage de l'application : la démo affiche des alertes dès le lancement, sans attendre 7 h.
 *   Désactivable (app.notifications.check-on-startup=false), ce que font les tests pour rester déterministes.
 */
@Component
public class NotificationScheduler {

    private static final Logger log = LoggerFactory.getLogger(NotificationScheduler.class);

    private final NotificationCheckService notificationCheckService;
    private final boolean checkOnStartup;

    public NotificationScheduler(NotificationCheckService notificationCheckService,
                                 @Value("${app.notifications.check-on-startup}") boolean checkOnStartup) {
        this.notificationCheckService = notificationCheckService;
        this.checkOnStartup = checkOnStartup;
    }

    /**
     * Le cron et le fuseau viennent de la configuration (« - » désactive la tâche, utilisé par les tests).
     * Pas de try/catch ici : en cas d'erreur, le planificateur de Spring la journalise lui-même et relance
     * la tâche normalement le lendemain.
     */
    @Scheduled(cron = "${app.notifications.check-cron}", zone = "${app.time-zone}")
    public void dailyCheck() {
        notificationCheckService.checkNow();
    }

    /**
     * ApplicationReadyEvent : l'application est entièrement démarrée (migrations Flyway et données de démo
     * appliquées). Une erreur est journalisée sans être relancée : une vérification d'alertes ratée ne doit
     * pas empêcher l'application de démarrer.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void checkAtStartup() {
        if (!checkOnStartup) {
            return;
        }
        try {
            notificationCheckService.checkNow();
        } catch (RuntimeException exception) {
            log.error("Vérification des notifications au démarrage impossible", exception);
        }
    }
}
