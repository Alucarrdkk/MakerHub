import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';

import { ErrorState, LoadingState } from '../../../shared/components/states/states';
import { AiUsageSummary, callCountLabel, costLabel } from '../../../shared/models/ai-usage';
import { getErrorMessage } from '../../../shared/models/api-error';
import { AiUsageService } from '../ai-usage.service';

/**
 * Carte « Coût de l'IA » de la page Paramètres : ce que l'assistant et les rapports ont coûté ce mois-ci,
 * le mois précédent et depuis le début. Lecture seule : les totaux sont calculés par le serveur.
 */
@Component({
  selector: 'app-ai-usage-card',
  imports: [ErrorState, LoadingState],
  templateUrl: './ai-usage-card.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AiUsageCard {
  private readonly aiUsageService = inject(AiUsageService);

  private readonly summary = signal<AiUsageSummary | null>(null);
  readonly loadError = signal<string | null>(null);

  /** Les trois périodes, prêtes à afficher ; null tant que le total n'est pas chargé. */
  readonly periods = computed(() => {
    const summary = this.summary();
    if (!summary) {
      return null;
    }
    return [
      { label: 'Ce mois-ci', totals: summary.currentMonth },
      { label: 'Mois précédent', totals: summary.previousMonth },
      { label: 'Depuis le début', totals: summary.allTime },
    ].map(({ label, totals }) => ({
      label,
      cost: costLabel(totals.estimatedCostUsd),
      calls: callCountLabel(totals.callCount, totals.unknownCostCallCount),
      split: `Assistant ${costLabel(totals.assistantCostUsd)} · Rapports ${costLabel(totals.weeklyReportCostUsd)}`,
    }));
  });

  /** Le total depuis le début contient tous les appels : il suffit à savoir s'il y en a au coût inconnu. */
  readonly hasUnknownCosts = computed(
    () => (this.summary()?.allTime.unknownCostCallCount ?? 0) > 0,
  );

  constructor() {
    this.load();
  }

  load(): void {
    this.loadError.set(null);
    this.aiUsageService.getSummary().subscribe({
      next: (summary) => this.summary.set(summary),
      error: (error: unknown) => this.loadError.set(getErrorMessage(error)),
    });
  }
}
