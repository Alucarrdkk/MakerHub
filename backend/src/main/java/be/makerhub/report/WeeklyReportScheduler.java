package be.makerhub.report;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import be.makerhub.ai.AiStatus;

/**
 * Génération automatique du rapport hebdomadaire, le lundi à 7 h (heure de l'atelier) par défaut.
 *
 * Volontairement prudente : rien si l'IA n'est pas configurée, rien si le rapport de la semaine existe déjà
 * (il a pu être généré à la main), et une erreur est journalisée sans nouvelle tentative automatique (chaque
 * tentative coûte un appel au modèle ; la génération manuelle reste possible). Aucune génération au démarrage.
 */
@Component
public class WeeklyReportScheduler {

    private static final Logger log = LoggerFactory.getLogger(WeeklyReportScheduler.class);

    private final WeeklyReportService weeklyReportService;
    private final AiStatus aiStatus;

    public WeeklyReportScheduler(WeeklyReportService weeklyReportService, AiStatus aiStatus) {
        this.weeklyReportService = weeklyReportService;
        this.aiStatus = aiStatus;
    }

    /** Le cron et le fuseau viennent de la configuration (« - » désactive la tâche, utilisé par les tests). */
    @Scheduled(cron = "${app.reports.weekly-cron}", zone = "${app.time-zone}")
    public void generateWeeklyReport() {
        if (!aiStatus.isConfigured()) {
            log.info("Rapport hebdomadaire non généré : assistant non configuré");
            return;
        }
        if (weeklyReportService.existsForLastCompletedWeek()) {
            log.info("Rapport hebdomadaire déjà présent pour la semaine écoulée : rien à générer");
            return;
        }
        try {
            weeklyReportService.generate(GenerationMode.SCHEDULED, null);
            log.info("Rapport hebdomadaire généré");
        } catch (RuntimeException exception) {
            log.error("Rapport hebdomadaire non généré", exception);
        }
    }
}
