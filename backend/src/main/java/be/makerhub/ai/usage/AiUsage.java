package be.makerhub.ai.usage;

import java.math.BigDecimal;
import java.time.Instant;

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

import be.makerhub.ai.AiCost;
import be.makerhub.ai.AiFeature;
import be.makerhub.user.User;

/**
 * Un appel à l'IA et son coût estimé, correspondant à la table {@code ai_usage} (migration V14).
 * Jamais modifié après sa création : le coût reste celui du tarif en vigueur le jour de l'appel.
 * Ni la question ni la réponse ne sont conservées.
 */
@Entity
@Table(name = "ai_usage")
public class AiUsage {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    // Null pour le rapport planifié, ou si le compte a été supprimé (ON DELETE SET NULL)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id", updatable = false)
    private User user;

    // Stocké en texte pour rester lisible en base et cohérent avec le CHECK SQL
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private AiFeature feature;

    @Column(name = "ai_provider", nullable = false, updatable = false, length = 30)
    private String aiProvider;

    @Column(name = "ai_model", nullable = false, updatable = false, length = 100)
    private String aiModel;

    @Column(name = "input_tokens", updatable = false)
    private Integer inputTokens;

    @Column(name = "output_tokens", updatable = false)
    private Integer outputTokens;

    // Null = coût inconnu, à ne pas confondre avec un coût nul
    @Column(name = "estimated_cost_usd", updatable = false, precision = 12, scale = 6)
    private BigDecimal estimatedCostUsd;

    @Column(nullable = false, updatable = false, length = 20)
    private String outcome;

    /** Constructeur vide exigé par JPA. */
    protected AiUsage() {
    }

    /** @param user auteur de l'appel ; null pour une tâche planifiée */
    public AiUsage(Instant createdAt, User user, AiFeature feature, String aiProvider, String aiModel, AiCost cost,
                   String outcome) {
        this.createdAt = createdAt;
        this.user = user;
        this.feature = feature;
        this.aiProvider = aiProvider;
        this.aiModel = aiModel;
        this.inputTokens = cost.inputTokens();
        this.outputTokens = cost.outputTokens();
        this.estimatedCostUsd = cost.estimatedUsd();
        this.outcome = outcome;
    }
}
