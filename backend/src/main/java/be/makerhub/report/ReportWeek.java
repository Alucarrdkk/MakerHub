package be.makerhub.report;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.IsoFields;
import java.time.temporal.TemporalAdjusters;

/**
 * Semaine ISO couverte par un rapport : du lundi 00:00 au lundi suivant 00:00, dans le fuseau de l'atelier.
 *
 * @param start      lundi de la semaine
 * @param end        dimanche de la semaine (pour l'affichage)
 * @param from       début de la semaine (inclus), en instant : borne des requêtes sur les mouvements et les bons
 * @param to         lundi suivant à 00:00 (exclu)
 * @param weekNumber numéro de semaine ISO (1 à 53)
 */
public record ReportWeek(LocalDate start, LocalDate end, Instant from, Instant to, int weekNumber) {

    /**
     * Dernière semaine COMPLÈTE : le lundi à 7 h, c'est la semaine qui vient de se terminer, et un rapport
     * demandé un mercredi porte aussi sur la semaine précédente (la semaine en cours n'est pas finie).
     */
    public static ReportWeek lastCompleted(Clock clock) {
        LocalDate thisMonday = LocalDate.now(clock).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        return of(thisMonday.minusWeeks(1), clock.getZone());
    }

    /**
     * Semaine qui commence le lundi donné. Les bornes passent par atStartOfDay(zone) : une semaine qui contient
     * un changement d'heure dure ainsi 167 ou 169 heures, sans perdre ni compter deux fois une heure.
     */
    public static ReportWeek of(LocalDate monday, ZoneId zone) {
        return new ReportWeek(
                monday,
                endOf(monday),
                monday.atStartOfDay(zone).toInstant(),
                monday.plusWeeks(1).atStartOfDay(zone).toInstant(),
                numberOf(monday));
    }

    /** Dimanche de la semaine qui commence ce lundi. */
    public static LocalDate endOf(LocalDate monday) {
        return monday.plusDays(6);
    }

    /** Numéro de semaine ISO : la semaine 1 est celle qui contient le premier jeudi de l'année. */
    public static int numberOf(LocalDate monday) {
        return monday.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR);
    }
}
