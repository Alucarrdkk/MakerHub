package be.makerhub.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.ai.AiAnswer;
import be.makerhub.ai.AiClient;
import be.makerhub.ai.AiCost;
import be.makerhub.ai.AiException;
import be.makerhub.ai.AiFailure;
import be.makerhub.ai.AiPrompt;
import be.makerhub.ai.AiProvider;
import be.makerhub.ai.AiStatus;
import be.makerhub.company.CompanyProfileService;
import be.makerhub.company.CompanyTestData;
import be.makerhub.report.dto.WeeklyReportDetail;
import be.makerhub.user.Role;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Tests unitaires de WeeklyReportService (collaborateurs simulés, horloge fixe) : ordre des étapes, appel au
 * modèle sans outil, auteur selon le mode, et rien de fait quand l'IA n'est pas configurée.
 */
@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class WeeklyReportServiceTest {

    private static final User AUTHOR = new User("magasinier", "hash", "Marc Magasinier", Role.MAGASINIER);

    private static final ZoneId BRUSSELS = ZoneId.of("Europe/Brussels");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-30T06:00:00Z"), BRUSSELS);
    private static final LocalDate WEEK_START = LocalDate.of(2026, 11, 23);
    private static final AiStatus CONFIGURED =
            new AiStatus("anthropic", "test-key", "claude-opus-5-5", "not-set", "gemini-3.5-flash");

    @Mock
    private WeeklyReportRepository weeklyReportRepository;
    @Mock
    private WeeklyReportFactsService factsService;
    @Mock
    private AiClient aiClient;
    @Mock
    private UserService userService;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Mock
    private CompanyProfileService companyProfileService;

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @BeforeEach
    void runTransactionsInline() {
        lenient().when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                invocation.<TransactionCallback<?>>getArgument(0).doInTransaction(null));
        lenient().when(weeklyReportRepository.saveAndFlush(any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(companyProfileService.current()).thenReturn(CompanyTestData.DEMO_COMPANY);
    }

    /** Sans IA configurée : 503, et rien d'autre (ni calcul, ni appel, ni écriture). */
    @Test
    void generate_whenNotConfigured_doesNothing() {
        AiStatus notConfigured = new AiStatus("anthropic", "not-set", "claude-opus-5-5", "not-set", "gemini-3.5-flash");

        assertThatThrownBy(() -> service(notConfigured).generate(GenerationMode.MANUAL, "magasinier"))
                .isInstanceOfSatisfying(AiException.class,
                        exception -> assertThat(exception.getFailure()).isEqualTo(AiFailure.NOT_CONFIGURED));
        verifyNoInteractions(factsService, aiClient, weeklyReportRepository, transactionTemplate);
    }

    /** Le modèle reçoit les consignes et le JSON des faits, SANS outil ; la semaine est la dernière complète. */
    @Test
    void generate_sendsTheFactsAsJsonWithoutTools() {
        WeeklyReportFacts facts = facts();
        when(factsService.calculate(ReportWeek.of(WEEK_START, BRUSSELS))).thenReturn(facts);
        when(aiClient.generate(any())).thenReturn(claudeAnswer("Rapport", false));
        when(weeklyReportRepository.findByWeekStart(WEEK_START)).thenReturn(Optional.empty());

        WeeklyReportDetail detail = service(CONFIGURED).generate(GenerationMode.SCHEDULED, null);

        ArgumentCaptor<AiPrompt> prompt = ArgumentCaptor.forClass(AiPrompt.class);
        verify(aiClient).generate(prompt.capture());
        // Consignes rédigées pour l'entreprise de la fiche
        assertThat(prompt.getValue().systemPrompt()).isEqualTo(WeeklyReportPrompts.systemPrompt("Atelier Dupont"));
        assertThat(prompt.getValue().history()).isEmpty();
        assertThat(prompt.getValue().tools()).isNull();
        assertThat(prompt.getValue().toolContext()).isEmpty();
        assertThat(jsonMapper.readTree(prompt.getValue().userMessage()))
                .isEqualTo(jsonMapper.readTree(jsonMapper.writeValueAsString(facts)));
        assertThat(detail.weekStart()).isEqualTo(WEEK_START);
        assertThat(detail.generationMode()).isEqualTo(GenerationMode.SCHEDULED);
        assertThat(detail.generatedByName()).isNull();
        assertThat(detail.generatedAt()).isEqualTo(CLOCK.instant());
        // Génération planifiée : pas d'auteur à charger
        verify(userService, never()).getByUsername(any());
    }

    /** Le modèle échoue : l'erreur remonte et rien n'est enregistré. */
    @Test
    void generate_whenModelFails_savesNothing() {
        when(factsService.calculate(any())).thenReturn(facts());
        when(aiClient.generate(any())).thenThrow(new AiException(AiFailure.TIMEOUT));

        assertThatThrownBy(() -> service(CONFIGURED).generate(GenerationMode.MANUAL, "magasinier"))
                .isInstanceOf(AiException.class);
        verifyNoInteractions(weeklyReportRepository, transactionTemplate);
    }

    /**
     * Un rapport a été généré à la main PENDANT la rédaction du rapport planifié (jusqu'à 90 s) : le rapport
     * planifié, sans auteur, ne l'écrase pas.
     */
    @Test
    void generate_scheduled_neverReplacesAReportCreatedMeanwhile(CapturedOutput output) {
        WeeklyReport manual = new WeeklyReport(WEEK_START, "Rapport manuel", GenerationMode.MANUAL, AUTHOR,
                CLOCK.instant(), "anthropic", "claude-opus-5-5");
        when(factsService.calculate(any())).thenReturn(facts());
        when(aiClient.generate(any())).thenReturn(claudeAnswer("Rapport planifié", false));
        when(weeklyReportRepository.findByWeekStart(WEEK_START)).thenReturn(Optional.of(manual));

        WeeklyReportDetail detail = service(CONFIGURED).generate(GenerationMode.SCHEDULED, null);

        assertThat(detail.content()).isEqualTo("Rapport manuel");
        assertThat(detail.generationMode()).isEqualTo(GenerationMode.MANUAL);
        assertThat(detail.generatedByName()).isEqualTo("Marc Magasinier");
        verify(weeklyReportRepository, never()).saveAndFlush(any());
        assertThat(output).contains("Rapport hebdomadaire planifié non enregistré");
    }

    /** Une génération MANUELLE, elle, remplace bien le rapport existant de la semaine. */
    @Test
    void generate_manual_replacesTheExistingReport() {
        WeeklyReport scheduled = new WeeklyReport(WEEK_START, "Ancien rapport", GenerationMode.SCHEDULED, null,
                CLOCK.instant(), "anthropic", "claude-opus-5-5");
        when(factsService.calculate(any())).thenReturn(facts());
        when(aiClient.generate(any())).thenReturn(claudeAnswer("Nouveau rapport", false));
        when(weeklyReportRepository.findByWeekStart(WEEK_START)).thenReturn(Optional.of(scheduled));
        when(userService.getByUsername("magasinier")).thenReturn(AUTHOR);

        WeeklyReportDetail detail = service(CONFIGURED).generate(GenerationMode.MANUAL, "magasinier");

        assertThat(detail.content()).isEqualTo("Nouveau rapport");
        assertThat(detail.generationMode()).isEqualTo(GenerationMode.MANUAL);
        verify(weeklyReportRepository).saveAndFlush(scheduled);
    }

    /** Rapport coupé par la limite de jetons : enregistré avec une mention visible, et signalé dans le journal. */
    @Test
    void generate_withTruncatedAnswer_marksTheReportIncomplete(CapturedOutput output) {
        when(factsService.calculate(any())).thenReturn(facts());
        when(aiClient.generate(any())).thenReturn(claudeAnswer("## En bref\nDébut du rapport", true));
        when(weeklyReportRepository.findByWeekStart(WEEK_START)).thenReturn(Optional.empty());

        WeeklyReportDetail detail = service(CONFIGURED).generate(GenerationMode.SCHEDULED, null);

        assertThat(detail.content()).isEqualTo(
                "## En bref\nDébut du rapport\n\n**Rapport incomplet : la rédaction a été interrompue.**");
        assertThat(output).contains("incomplet : rédaction coupée par la limite de jetons");
    }

    /** Même coupé à la taille maximale stockée, un rapport incomplet garde sa mention en fin de texte. */
    @Test
    void contentOf_keepsTheNoticeWithinTheMaximumLength() {
        String content = WeeklyReportService.contentOf(
                claudeAnswer("x".repeat(WeeklyReport.MAX_CONTENT_LENGTH + 10), true));

        assertThat(content).hasSize(WeeklyReport.MAX_CONTENT_LENGTH).endsWith(WeeklyReportService.TRUNCATED_NOTICE);
        assertThat(WeeklyReportService.contentOf(claudeAnswer("Complet", false))).isEqualTo("Complet");
    }

    /** Le rapport garde le fournisseur et le modèle qui l'ont réellement rédigé (ici Gemini, par défaut). */
    @Test
    void generate_storesTheProviderAndModelThatAnswered() {
        when(factsService.calculate(any())).thenReturn(facts());
        when(aiClient.generate(any()))
                .thenReturn(new AiAnswer("Rapport", false, AiProvider.GOOGLE_GEN_AI, "gemini-3.5-flash",
                        AiCost.UNKNOWN));
        when(weeklyReportRepository.findByWeekStart(WEEK_START)).thenReturn(Optional.empty());

        WeeklyReportDetail detail = service(CONFIGURED).generate(GenerationMode.SCHEDULED, null);

        ArgumentCaptor<WeeklyReport> saved = ArgumentCaptor.forClass(WeeklyReport.class);
        verify(weeklyReportRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getAiProvider()).isEqualTo("google-genai");
        assertThat(detail.aiModel()).isEqualTo("gemini-3.5-flash");
    }

    private static AiAnswer claudeAnswer(String text, boolean truncated) {
        return new AiAnswer(text, truncated, AiProvider.ANTHROPIC, "claude-opus-5-5", AiCost.UNKNOWN);
    }

    private WeeklyReportService service(AiStatus status) {
        return new WeeklyReportService(weeklyReportRepository, factsService, aiClient, status, userService,
                companyProfileService, jsonMapper, transactionTemplate, CLOCK);
    }

    private static WeeklyReportFacts facts() {
        return new WeeklyReportFacts(
                new WeeklyReportFacts.Period(WEEK_START, WEEK_START.plusDays(6), 48, LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 12, 6)),
                new WeeklyReportFacts.Movements(2, 1, List.of(new WeeklyReportFacts.UnitTotals("pièce", 10, 4)), List.of()),
                new WeeklyReportFacts.OrdersValidated(0, BigDecimal.ZERO.setScale(2), List.of()),
                new WeeklyReportFacts.Deliveries(List.of(), List.of()),
                List.of(),
                new WeeklyReportFacts.ForecastNextWeek(List.of(), List.of()),
                List.of());
    }
}
