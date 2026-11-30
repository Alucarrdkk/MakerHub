package be.makerhub.report.dto;

import java.time.Instant;
import java.time.LocalDate;

import be.makerhub.report.GenerationMode;

/**
 * Rapport tel qu'il apparaît dans la liste. weekStart (lundi) et weekEnd (dimanche) au format AAAA-MM-JJ ;
 * generatedAt est un instant ISO-8601 en UTC ; generatedByName vaut null pour un rapport automatique
 * (ou si le compte de l'auteur a été supprimé).
 */
public record WeeklyReportSummary(
        Long id,
        LocalDate weekStart,
        LocalDate weekEnd,
        int weekNumber,
        Instant generatedAt,
        GenerationMode generationMode,
        String generatedByName,
        String aiModel) {
}
