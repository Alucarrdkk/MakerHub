package be.makerhub.ai.usage;

import java.time.Instant;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/** Accès à la table ai_usage. */
public interface AiUsageRepository extends JpaRepository<AiUsage, Long> {

    /**
     * Totaux par fonctionnalité sur la période [from ; to[. Une fonctionnalité sans appel est absente du résultat.
     * COUNT(colonne) ignore les valeurs nulles : il compte donc les appels dont le coût est connu.
     */
    @Query("""
            SELECT new be.makerhub.ai.usage.FeatureUsage(
                usage.feature, COUNT(usage), COUNT(usage.estimatedCostUsd), SUM(usage.estimatedCostUsd))
            FROM AiUsage usage
            WHERE usage.createdAt >= :from AND usage.createdAt < :to
            GROUP BY usage.feature
            """)
    List<FeatureUsage> sumByFeature(Instant from, Instant to);
}
