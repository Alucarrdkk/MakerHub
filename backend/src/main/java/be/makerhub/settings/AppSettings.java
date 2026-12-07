package be.makerhub.settings;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import be.makerhub.user.User;

/**
 * Paramètres de gestion réglables par un responsable, correspondant à la table {@code app_settings} (migrations V9
 * et V10).
 * La table n'a qu'UNE ligne (id = 1, garanti par la base) : elle est créée par la migration, jamais par l'application.
 * Les bornes de chaque valeur sont contrôlées par la requête (Bean Validation) puis par la base (CHECK).
 */
@Entity
@Table(name = "app_settings")
public class AppSettings {

    /** Identifiant de la seule ligne de paramètres. */
    public static final short SINGLE_ROW_ID = 1;

    @Id
    private Short id;

    @Column(name = "approval_threshold", nullable = false, precision = 12, scale = 2)
    private BigDecimal approvalThreshold;

    @Column(name = "order_margin_days", nullable = false)
    private int orderMarginDays;

    @Column(name = "coverage_days", nullable = false)
    private int coverageDays;

    @Column(name = "unusual_consumption_ratio", nullable = false, precision = 3, scale = 2)
    private BigDecimal unusualConsumptionRatio;

    // Identifiant du fournisseur d'IA choisi (AiProvider.id) ; null tant que le responsable n'en a choisi aucun.
    // Le fournisseur qui répond réellement est calculé par AppSettingsService.effectiveAiProvider
    @Column(name = "ai_provider", length = 20)
    private String aiProvider;

    // Null tant que les valeurs d'origine n'ont jamais été modifiées
    @Column(name = "updated_at")
    private Instant updatedAt;

    // Facultatif en base : devient null si le compte de l'auteur est supprimé (ON DELETE SET NULL)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "updated_by")
    private User updatedBy;

    /** Constructeur vide exigé par JPA. */
    protected AppSettings() {
    }

    /**
     * Remplace toutes les valeurs et enregistre l'auteur et l'instant de la modification.
     * Montant et coefficient ramenés à 2 décimales : « 600 » est renvoyé « 600.00 », comme il sera relu en base.
     *
     * @param aiProvider identifiant du fournisseur d'IA déjà validé par AppSettingsService (null = aucun choix)
     */
    public void update(ManagementSettings values, String aiProvider, User author, Instant at) {
        this.approvalThreshold = values.approvalThreshold().setScale(2, RoundingMode.HALF_UP);
        this.orderMarginDays = values.orderMarginDays();
        this.coverageDays = values.coverageDays();
        this.unusualConsumptionRatio = values.unusualConsumptionRatio().setScale(2, RoundingMode.HALF_UP);
        this.aiProvider = aiProvider;
        this.updatedBy = author;
        // Tronqué à la microseconde, la précision de PostgreSQL : la date renvoyée est identique à celle relue ensuite
        this.updatedAt = at.truncatedTo(ChronoUnit.MICROS);
    }

    /** Copie immuable des valeurs, pour les services qui les appliquent. */
    public ManagementSettings toValues() {
        return new ManagementSettings(approvalThreshold, orderMarginDays, coverageDays, unusualConsumptionRatio);
    }

    public Short getId() {
        return id;
    }

    public BigDecimal getApprovalThreshold() {
        return approvalThreshold;
    }

    public int getOrderMarginDays() {
        return orderMarginDays;
    }

    public int getCoverageDays() {
        return coverageDays;
    }

    public BigDecimal getUnusualConsumptionRatio() {
        return unusualConsumptionRatio;
    }

    public String getAiProvider() {
        return aiProvider;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public User getUpdatedBy() {
        return updatedBy;
    }
}
