package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import be.makerhub.ai.AiException;
import be.makerhub.ai.AiFailure;
import be.makerhub.ai.AiStatus;

/**
 * Génération planifiée du lundi : prudente (rien sans IA configurée, rien si le rapport existe déjà) et sans
 * nouvelle tentative en cas d'erreur (chaque appel au modèle coûte).
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class WeeklyReportSchedulerTest {

    private static final AiStatus CONFIGURED =
            new AiStatus("anthropic", "test-key", "claude-opus-5-5", "not-set", "gemini-3.5-flash");
    private static final AiStatus NOT_CONFIGURED =
            new AiStatus("anthropic", "not-set", "claude-opus-5-5", "not-set", "gemini-3.5-flash");

    @Mock
    private WeeklyReportService weeklyReportService;

    @Test
    void generateWeeklyReport_whenNotConfigured_doesNothing(CapturedOutput output) {
        new WeeklyReportScheduler(weeklyReportService, NOT_CONFIGURED).generateWeeklyReport();

        verifyNoInteractions(weeklyReportService);
        assertThat(output).contains("Rapport hebdomadaire non généré : assistant non configuré");
    }

    /** Rapport déjà généré à la main pour cette semaine : on ne le remplace pas (et on ne paie pas un appel). */
    @Test
    void generateWeeklyReport_whenReportAlreadyExists_doesNotCallTheModel() {
        when(weeklyReportService.existsForLastCompletedWeek()).thenReturn(true);

        new WeeklyReportScheduler(weeklyReportService, CONFIGURED).generateWeeklyReport();

        verify(weeklyReportService).existsForLastCompletedWeek();
        verifyNoMoreInteractions(weeklyReportService);
    }

    @Test
    void generateWeeklyReport_generatesAScheduledReportWithoutAuthor() {
        when(weeklyReportService.existsForLastCompletedWeek()).thenReturn(false);

        new WeeklyReportScheduler(weeklyReportService, CONFIGURED).generateWeeklyReport();

        verify(weeklyReportService).generate(GenerationMode.SCHEDULED, null);
    }

    /** Une erreur est journalisée, jamais relancée (la tâche planifiée ne doit pas planter) ni retentée. */
    @Test
    void generateWeeklyReport_whenGenerationFails_logsTheErrorWithoutRetrying(CapturedOutput output) {
        when(weeklyReportService.existsForLastCompletedWeek()).thenReturn(false);
        when(weeklyReportService.generate(GenerationMode.SCHEDULED, null))
                .thenThrow(new AiException(AiFailure.PROVIDER_ERROR));

        new WeeklyReportScheduler(weeklyReportService, CONFIGURED).generateWeeklyReport();

        verify(weeklyReportService).generate(GenerationMode.SCHEDULED, null);
        assertThat(output).contains("Rapport hebdomadaire non généré");
    }
}
