package be.makerhub.ai.usage;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.ai.AiCost;
import be.makerhub.ai.AiFeature;
import be.makerhub.ai.AiProviderStatus;
import be.makerhub.ai.usage.dto.AiUsageSummaryResponse;
import be.makerhub.ai.usage.dto.AiUsageTotals;

/**
 * Suivi du coût de l'IA : enregistre chaque appel (appelé par AiClient, seul point d'accès au modèle) et calcule
 * les totaux affichés au responsable.
 */
@Service
@Transactional(readOnly = true)
public class AiUsageService {

    private final AiUsageRepository aiUsageRepository;
    private final Clock clock;

    public AiUsageService(AiUsageRepository aiUsageRepository, Clock clock) {
        this.aiUsageRepository = aiUsageRepository;
        this.clock = clock;
    }

    /**
     * Enregistre un appel, réussi ou non. Sans auteur : un total des dépenses n'en a pas besoin.
     *
     * @param target  fournisseur et modèle appelés
     * @param outcome issue de l'appel (OK, TRUNCATED ou la raison de l'échec)
     */
    @Transactional
    public void record(AiFeature feature, AiProviderStatus target, AiCost cost, String outcome) {
        aiUsageRepository.save(new AiUsage(clock.instant(), feature, target.provider().id(), target.model(), cost,
                outcome));
    }

    /** Totaux du mois en cours, du mois précédent et depuis le début. Les mois suivent le fuseau de l'atelier. */
    public AiUsageSummaryResponse summary() {
        YearMonth month = YearMonth.now(clock);
        Instant monthStart = startOf(month);
        Instant nextMonthStart = startOf(month.plusMonths(1));
        return new AiUsageSummaryResponse(
                totals(monthStart, nextMonthStart),
                totals(startOf(month.minusMonths(1)), monthStart),
                totals(Instant.EPOCH, nextMonthStart));
    }

    private Instant startOf(YearMonth month) {
        return month.atDay(1).atStartOfDay(clock.getZone()).toInstant();
    }

    private AiUsageTotals totals(Instant from, Instant to) {
        List<FeatureUsage> usages = aiUsageRepository.sumByFeature(from, to);
        long callCount = usages.stream().mapToLong(FeatureUsage::callCount).sum();
        long knownCostCallCount = usages.stream().mapToLong(FeatureUsage::knownCostCallCount).sum();
        BigDecimal assistantCost = costOf(AiFeature.ASSISTANT, usages);
        BigDecimal weeklyReportCost = costOf(AiFeature.WEEKLY_REPORT, usages);
        return new AiUsageTotals(callCount, callCount - knownCostCallCount, assistantCost.add(weeklyReportCost),
                assistantCost, weeklyReportCost);
    }

    /** Coût d'une fonctionnalité ; 0 si elle n'a pas été utilisée ou si aucun de ses coûts n'est connu. */
    private static BigDecimal costOf(AiFeature feature, List<FeatureUsage> usages) {
        return usages.stream()
                .filter(usage -> usage.feature() == feature)
                .map(FeatureUsage::estimatedCostUsd)
                .filter(Objects::nonNull)
                .findFirst()
                .orElse(BigDecimal.ZERO);
    }
}
