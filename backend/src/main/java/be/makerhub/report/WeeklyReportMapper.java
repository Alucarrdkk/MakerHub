package be.makerhub.report;

import be.makerhub.report.dto.WeeklyReportDetail;
import be.makerhub.report.dto.WeeklyReportSummary;
import be.makerhub.user.User;

/**
 * Conversion entité → DTO, écrite à la main pour rester simple à lire. La fin et le numéro de la semaine
 * sont déduits du lundi (ReportWeek) : ils ne sont pas stockés. Lit l'auteur : il doit être chargé avec
 * le rapport (@EntityGraph) ou lu dans une transaction.
 */
public final class WeeklyReportMapper {

    private WeeklyReportMapper() {
    }

    public static WeeklyReportSummary toSummary(WeeklyReport report) {
        return new WeeklyReportSummary(
                report.getId(),
                report.getWeekStart(),
                ReportWeek.endOf(report.getWeekStart()),
                ReportWeek.numberOf(report.getWeekStart()),
                report.getGeneratedAt(),
                report.getGenerationMode(),
                authorName(report),
                report.getAiModel());
    }

    public static WeeklyReportDetail toDetail(WeeklyReport report) {
        return new WeeklyReportDetail(
                report.getId(),
                report.getWeekStart(),
                ReportWeek.endOf(report.getWeekStart()),
                ReportWeek.numberOf(report.getWeekStart()),
                report.getGeneratedAt(),
                report.getGenerationMode(),
                authorName(report),
                report.getAiModel(),
                report.getContent());
    }

    private static String authorName(WeeklyReport report) {
        User author = report.getGeneratedBy();
        return author == null ? null : author.getFullName();
    }
}
