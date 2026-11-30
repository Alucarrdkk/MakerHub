package be.makerhub.report;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import be.makerhub.user.User;

/**
 * Rapport hebdomadaire rédigé par l'IA, correspondant à la table {@code weekly_reports} (migration V7).
 * Une seule ligne par semaine (week_start unique) : une nouvelle génération REMPLACE le contenu
 * (replaceContent), on ne garde pas d'historique des versions d'une même semaine.
 */
@Entity
@Table(name = "weekly_reports")
public class WeeklyReport {

    /** Longueur maximale du texte, identique au CHECK ck_weekly_reports_content_length de la migration V7. */
    public static final int MAX_CONTENT_LENGTH = 20_000;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Lundi de la semaine couverte (CHECK en base : toujours un lundi)
    @Column(name = "week_start", nullable = false, updatable = false)
    private LocalDate weekStart;

    // Markdown restreint (colonne TEXT bornée par un CHECK)
    @Column(nullable = false, length = MAX_CONTENT_LENGTH)
    private String content;

    // Stocké en texte pour rester lisible en base et cohérent avec le CHECK SQL
    @Enumerated(EnumType.STRING)
    @Column(name = "generation_mode", nullable = false, length = 20)
    private GenerationMode generationMode;

    // Null pour un rapport automatique, ou si le compte de l'auteur a été supprimé (ON DELETE SET NULL)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "generated_by")
    private User generatedBy;

    @Column(name = "generated_at", nullable = false)
    private Instant generatedAt;

    @Column(name = "ai_provider", nullable = false, length = 30)
    private String aiProvider;

    @Column(name = "ai_model", nullable = false, length = 100)
    private String aiModel;

    /** Constructeur vide exigé par JPA. */
    protected WeeklyReport() {
    }

    /** @param generatedBy auteur d'une génération manuelle ; null pour la génération planifiée */
    public WeeklyReport(LocalDate weekStart, String content, GenerationMode generationMode, User generatedBy,
                        Instant generatedAt, String aiProvider, String aiModel) {
        this.weekStart = weekStart;
        replaceContent(content, generationMode, generatedBy, generatedAt, aiProvider, aiModel);
    }

    /** Nouvelle rédaction du rapport de la même semaine : tout change, sauf la semaine. */
    public void replaceContent(String content, GenerationMode generationMode, User generatedBy, Instant generatedAt,
                               String aiProvider, String aiModel) {
        this.content = content;
        this.generationMode = generationMode;
        this.generatedBy = generatedBy;
        // Tronqué à la microseconde, la précision de PostgreSQL : la date renvoyée est identique à celle relue
        this.generatedAt = generatedAt.truncatedTo(ChronoUnit.MICROS);
        this.aiProvider = aiProvider;
        this.aiModel = aiModel;
    }

    public Long getId() {
        return id;
    }

    public LocalDate getWeekStart() {
        return weekStart;
    }

    public String getContent() {
        return content;
    }

    public GenerationMode getGenerationMode() {
        return generationMode;
    }

    public User getGeneratedBy() {
        return generatedBy;
    }

    public Instant getGeneratedAt() {
        return generatedAt;
    }

    public String getAiProvider() {
        return aiProvider;
    }

    public String getAiModel() {
        return aiModel;
    }
}
