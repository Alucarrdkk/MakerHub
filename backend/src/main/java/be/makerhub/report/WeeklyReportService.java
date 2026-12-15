package be.makerhub.report;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import be.makerhub.ai.AiAnswer;
import be.makerhub.ai.AiClient;
import be.makerhub.ai.AiException;
import be.makerhub.ai.AiFailure;
import be.makerhub.ai.AiFeature;
import be.makerhub.ai.AiPrompt;
import be.makerhub.ai.AiStatus;
import be.makerhub.common.PageResponse;
import be.makerhub.common.Pagination;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.company.CompanyProfileService;
import be.makerhub.report.dto.WeeklyReportDetail;
import be.makerhub.report.dto.WeeklyReportSummary;
import be.makerhub.user.User;
import be.makerhub.user.UserService;

/**
 * Rapport hebdomadaire : les chiffres sont calculés en Java (WeeklyReportFactsService), le modèle ne fait
 * que les rédiger (ADR 0003). Un rapport par semaine : une nouvelle génération remplace le précédent.
 *
 * Pas de @Transactional sur la classe : la génération enchaîne une lecture, un appel au modèle qui peut durer
 * jusqu'à 90 s, puis une courte écriture. L'appel au modèle se fait HORS transaction, pour ne pas garder
 * une connexion à la base ouverte pendant ce temps.
 */
@Service
public class WeeklyReportService {

    /** Marque ajoutée au texte coupé parce qu'il dépassait la taille maximale stockée. */
    private static final String ELLIPSIS = "…";

    /**
     * Mention ajoutée à la fin d'un rapport coupé par la limite de jetons. En gras : c'est la mise en forme
     * reconnue par l'affichage Markdown restreint du frontend (l'italique y resterait du texte brut).
     */
    static final String TRUNCATED_NOTICE = "\n\n**Rapport incomplet : la rédaction a été interrompue.**";

    private static final Logger log = LoggerFactory.getLogger(WeeklyReportService.class);

    private final WeeklyReportRepository weeklyReportRepository;
    private final WeeklyReportFactsService factsService;
    private final AiClient aiClient;
    private final AiStatus aiStatus;
    private final UserService userService;
    // Nom de l'entreprise cliente, cité en tête des consignes de rédaction
    private final CompanyProfileService companyProfileService;
    private final JsonMapper jsonMapper;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    public WeeklyReportService(WeeklyReportRepository weeklyReportRepository, WeeklyReportFactsService factsService,
                               AiClient aiClient, AiStatus aiStatus, UserService userService,
                               CompanyProfileService companyProfileService, JsonMapper jsonMapper,
                               TransactionTemplate transactionTemplate, Clock clock) {
        this.weeklyReportRepository = weeklyReportRepository;
        this.factsService = factsService;
        this.aiClient = aiClient;
        this.aiStatus = aiStatus;
        this.userService = userService;
        this.companyProfileService = companyProfileService;
        this.jsonMapper = jsonMapper;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    /** Une page de rapports, la semaine la plus récente d'abord (sans le texte, pour une liste légère). */
    @Transactional(readOnly = true)
    public PageResponse<WeeklyReportSummary> search(int page, int size) {
        return PageResponse.from(weeklyReportRepository.findAllByOrderByWeekStartDesc(Pagination.pageRequest(page, size))
                .map(WeeklyReportMapper::toSummary));
    }

    @Transactional(readOnly = true)
    public WeeklyReportDetail findById(Long id) {
        return WeeklyReportMapper.toDetail(weeklyReportRepository.findWithAuthorById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Rapport hebdomadaire introuvable (id " + id + ")")));
    }

    /** Le rapport de la dernière semaine complète existe-t-il déjà ? (la tâche planifiée ne le refait pas) */
    @Transactional(readOnly = true)
    public boolean existsForLastCompletedWeek() {
        return weeklyReportRepository.existsByWeekStart(ReportWeek.lastCompleted(clock).start());
    }

    /**
     * Génère le rapport de la dernière semaine complète, ou REMPLACE celui qui existe déjà (génération manuelle).
     * 1. IA non configurée → 503, rien n'est créé ; 2. calcul des faits ; 3. rédaction par le modèle, hors
     * transaction ; 4. enregistrement dans une courte transaction.
     * Deux générations simultanées de la même semaine : la seconde insertion heurte la contrainte unique
     * (DataIntegrityViolationException → 409), aucun doublon n'est possible.
     * Génération planifiée : elle ne remplace JAMAIS un rapport existant (voir save), elle renvoie alors celui-ci.
     *
     * @param username auteur d'une génération manuelle ; null pour la génération planifiée
     * @throws AiException si le modèle n'a pas pu rédiger le rapport (503, 422, 502, 504)
     */
    public WeeklyReportDetail generate(GenerationMode mode, String username) {
        if (!aiStatus.isConfigured()) {
            throw new AiException(AiFailure.NOT_CONFIGURED);
        }
        ReportWeek week = ReportWeek.lastCompleted(clock);
        WeeklyReportFacts facts = factsService.calculate(week);
        // Le JSON est le message de l'utilisateur ; aucun outil : le modèle ne peut ni chercher ni écrire.
        // Rédigé par le fournisseur effectif (choisi par le responsable), comme les réponses de l'assistant
        String systemPrompt = WeeklyReportPrompts.systemPrompt(companyProfileService.current().name());
        AiAnswer answer = aiClient.generate(new AiPrompt(AiFeature.WEEKLY_REPORT, systemPrompt, List.of(),
                jsonMapper.writeValueAsString(facts), null, Map.of(), username));
        if (answer.truncated()) {
            log.warn("Rapport hebdomadaire de la semaine du {} incomplet : rédaction coupée par la limite de jetons",
                    week.start());
        }
        return transactionTemplate.execute(status -> save(week, contentOf(answer), mode, username, answer));
    }

    /**
     * Enregistre le rapport. La tâche planifiée vérifie l'existence du rapport AVANT la rédaction (jusqu'à 90 s) :
     * si un utilisateur en a généré un entre-temps, le rapport planifié (sans auteur) ne doit pas l'écraser.
     */
    private WeeklyReportDetail save(ReportWeek week, String content, GenerationMode mode, String username,
                                    AiAnswer answer) {
        Optional<WeeklyReport> existing = weeklyReportRepository.findByWeekStart(week.start());
        if (mode == GenerationMode.SCHEDULED && existing.isPresent()) {
            log.info("Rapport hebdomadaire planifié non enregistré : un rapport de la semaine du {} a été généré "
                    + "entre-temps et il est conservé", week.start());
            return WeeklyReportMapper.toDetail(existing.get());
        }
        User author = mode == GenerationMode.MANUAL ? userService.getByUsername(username) : null;
        WeeklyReport report = existing
                .map(current -> {
                    current.replaceContent(content, mode, author, clock.instant(), answer.provider().id(), answer.model());
                    return current;
                })
                .orElseGet(() -> new WeeklyReport(week.start(), content, mode, author, clock.instant(),
                        answer.provider().id(), answer.model()));
        // saveAndFlush : une violation de la contrainte unique est levée ici, traduite par Spring en
        // DataIntegrityViolationException (409), plutôt qu'au moment du commit
        return WeeklyReportMapper.toDetail(weeklyReportRepository.saveAndFlush(report));
    }

    /**
     * Texte enregistré : la base refuse plus de 20 000 caractères, une réponse anormalement longue est donc coupée ;
     * un rapport interrompu par la limite de jetons se termine par une mention visible, pour ne pas passer pour complet.
     */
    static String contentOf(AiAnswer answer) {
        if (!answer.truncated()) {
            return limitLength(answer.text(), WeeklyReport.MAX_CONTENT_LENGTH);
        }
        return limitLength(answer.text(), WeeklyReport.MAX_CONTENT_LENGTH - TRUNCATED_NOTICE.length()) + TRUNCATED_NOTICE;
    }

    private static String limitLength(String text, int maxLength) {
        if (text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength - ELLIPSIS.length()) + ELLIPSIS;
    }
}
