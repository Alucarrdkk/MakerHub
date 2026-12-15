package be.makerhub.report.dto;

import java.time.Instant;
import java.time.LocalDate;

import be.makerhub.report.GenerationMode;

/**
 * Rapport complet : les champs de WeeklyReportSummary, plus le texte (Markdown restreint : titres,
 * paragraphes, listes, gras).
 */
public record WeeklyReportDetail(
        Long id,
        LocalDate weekStart,
        LocalDate weekEnd,
        int weekNumber,
        Instant generatedAt,
        GenerationMode generationMode,
        String generatedByName,
        String aiModel,
        String content) {
}
