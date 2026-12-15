package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

import org.junit.jupiter.api.Test;

/**
 * Semaine couverte par le rapport : dernière semaine ISO COMPLÈTE, du lundi 00:00 au lundi suivant 00:00 dans le
 * fuseau de l'atelier. Horloges fixes : résultats identiques quel que soit le jour d'exécution.
 */
class ReportWeekTest {

    private static final ZoneId BRUSSELS = ZoneId.of("Europe/Brussels");

    /** Lundi 7 h (tâche planifiée) : la semaine qui vient de se terminer. */
    @Test
    void lastCompleted_onMondayMorning_isThePreviousWeek() {
        ReportWeek week = ReportWeek.lastCompleted(clockAt("2026-11-30T07:00"));

        assertThat(week.start()).isEqualTo(LocalDate.of(2026, 11, 23));
        assertThat(week.end()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(week.weekNumber()).isEqualTo(48);
        // Minuit à Bruxelles (UTC+1 en hiver)
        assertThat(week.from()).isEqualTo(Instant.parse("2026-11-22T23:00:00Z"));
        assertThat(week.to()).isEqualTo(Instant.parse("2026-11-29T23:00:00Z"));
    }

    /** Demandé un mercredi : la semaine en cours n'est pas finie, c'est la précédente. */
    @Test
    void lastCompleted_onWednesday_isThePreviousWeek() {
        assertThat(ReportWeek.lastCompleted(clockAt("2026-12-02T15:00")).start()).isEqualTo(LocalDate.of(2026, 11, 23));
    }

    /** Dimanche soir : la semaine en cours n'est pas encore terminée. */
    @Test
    void lastCompleted_onSundayEvening_isTheWeekBefore() {
        assertThat(ReportWeek.lastCompleted(clockAt("2026-11-29T23:30")).start()).isEqualTo(LocalDate.of(2026, 11, 16));
    }

    /** Lundi 0 h 30 à Bruxelles = dimanche 23 h 30 UTC : c'est la date de l'ATELIER qui compte, pas celle d'UTC. */
    @Test
    void lastCompleted_justAfterMidnightLocal_usesTheWorkshopDate() {
        Clock clock = Clock.fixed(Instant.parse("2026-11-29T23:30:00Z"), BRUSSELS);

        assertThat(ReportWeek.lastCompleted(clock).start()).isEqualTo(LocalDate.of(2026, 11, 23));
    }

    /** Passage à l'heure d'été (dimanche 29 mars 2026) : la semaine dure 167 heures, sans heure perdue ni doublée. */
    @Test
    void weekWithSpringDaylightSavingChange_lasts167Hours() {
        ReportWeek week = ReportWeek.lastCompleted(clockAt("2026-03-30T07:00"));

        assertThat(week.start()).isEqualTo(LocalDate.of(2026, 3, 23));
        assertThat(week.from()).isEqualTo(Instant.parse("2026-03-22T23:00:00Z"));
        // Le lundi suivant commence à minuit heure d'été (UTC+2)
        assertThat(week.to()).isEqualTo(Instant.parse("2026-03-29T22:00:00Z"));
        assertThat(Duration.between(week.from(), week.to())).isEqualTo(Duration.ofHours(167));
    }

    /** Retour à l'heure d'hiver (dimanche 25 octobre 2026) : la semaine dure 169 heures. */
    @Test
    void weekWithAutumnDaylightSavingChange_lasts169Hours() {
        ReportWeek week = ReportWeek.lastCompleted(clockAt("2026-10-26T07:00"));

        assertThat(week.start()).isEqualTo(LocalDate.of(2026, 10, 19));
        assertThat(week.from()).isEqualTo(Instant.parse("2026-10-18T22:00:00Z"));
        assertThat(week.to()).isEqualTo(Instant.parse("2026-10-25T23:00:00Z"));
        assertThat(Duration.between(week.from(), week.to())).isEqualTo(Duration.ofHours(169));
    }

    /** 2026 compte 53 semaines ISO : la semaine du 28 décembre 2026 au 3 janvier 2027 est la 53e. */
    @Test
    void weekAcrossNewYear_belongsToTheIsoYearOfItsThursday() {
        ReportWeek week = ReportWeek.lastCompleted(clockAt("2027-01-04T07:00"));

        assertThat(week.start()).isEqualTo(LocalDate.of(2026, 12, 28));
        assertThat(week.end()).isEqualTo(LocalDate.of(2027, 1, 3));
        assertThat(week.weekNumber()).isEqualTo(53);
    }

    /** Le 1er janvier 2027 (vendredi), la dernière semaine complète est la 52e de 2026. */
    @Test
    void lastCompleted_onNewYearsDay_isWeek52() {
        ReportWeek week = ReportWeek.lastCompleted(clockAt("2027-01-01T10:00"));

        assertThat(week.start()).isEqualTo(LocalDate.of(2026, 12, 21));
        assertThat(week.weekNumber()).isEqualTo(52);
    }

    /** La semaine du 29 décembre 2025 contient le 1er jeudi de 2026 : c'est la semaine 1 de 2026. */
    @Test
    void weekStartingInDecember_canBeWeekOneOfTheNextYear() {
        ReportWeek week = ReportWeek.lastCompleted(clockAt("2026-01-05T07:00"));

        assertThat(week.start()).isEqualTo(LocalDate.of(2025, 12, 29));
        assertThat(week.end()).isEqualTo(LocalDate.of(2026, 1, 4));
        assertThat(week.weekNumber()).isEqualTo(1);
    }

    /** Chaque jour de deux semaines : un lundi, terminé avant le jour courant, au plus 13 jours plus tôt. */
    @Test
    void lastCompleted_alwaysStartsOnAMondayOfACompletedWeek() {
        for (int day = 0; day < 14; day++) {
            Clock clock = Clock.offset(clockAt("2026-11-23T12:00"), Duration.ofDays(day));
            LocalDate today = LocalDate.now(clock);

            ReportWeek week = ReportWeek.lastCompleted(clock);

            assertThat(week.start().getDayOfWeek()).as("jour %s", today).isEqualTo(DayOfWeek.MONDAY);
            assertThat(week.end()).as("jour %s", today).isBefore(today);
            assertThat(week.start()).as("jour %s", today).isAfterOrEqualTo(today.minusDays(13));
        }
    }

    private static Clock clockAt(String localDateTime) {
        return Clock.fixed(LocalDateTime.parse(localDateTime).atZone(BRUSSELS).toInstant(), BRUSSELS);
    }
}
