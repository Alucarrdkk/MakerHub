import { DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';

import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { StockoutEstimate } from '../../shared/components/stockout-estimate/stockout-estimate';
import { getErrorMessage } from '../../shared/models/api-error';
import { Settings } from '../../shared/models/settings';
import {
  countForecasts,
  filterForecasts,
  Forecast,
  FORECAST_STATUS_BADGES,
  FORECAST_STATUS_LABELS,
  ForecastScope,
  ForecastStatus,
} from '../../shared/models/forecast';
import { SettingsService } from '../settings/settings.service';
import { ForecastService } from './forecast.service';

/**
 * Page « Prévisions de rupture » (deux rôles), en lecture seule : compteurs de synthèse,
 * tableau des produits dans l'ordre d'urgence fourni par le backend, et aide sur les formules.
 * Tous les calculs sont faits par le serveur ; la page se contente d'afficher et de filtrer.
 */
@Component({
  selector: 'app-forecasts',
  imports: [
    DecimalPipe,
    MatButtonModule,
    MatButtonToggleModule,
    MatExpansionModule,
    MatIconModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    RouterLink,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
    StockoutEstimate,
  ],
  templateUrl: './forecasts.html',
  styleUrl: './forecasts.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Forecasts {
  private readonly forecastService = inject(ForecastService);
  private readonly settingsService = inject(SettingsService);

  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = ['product', 'supplier', 'stock', 'consumption', 'stockout', 'status'];

  /** Liste complète reçue du serveur ; le filtre ne fait qu'en masquer une partie. */
  private readonly forecasts = signal<Forecast[]>([]);
  /** « À traiter » par défaut : le magasinier veut d'abord voir ce qui demande une action. */
  readonly scope = signal<ForecastScope>('TO_PROCESS');
  readonly visibleForecasts = computed(() => filterForecasts(this.forecasts(), this.scope()));
  /** Les compteurs portent toujours sur la liste complète, quel que soit le filtre. */
  readonly counters = computed(() => countForecasts(this.forecasts()));

  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);

  /**
   * Paramètres courants (marge « À commander », coefficient de hausse inhabituelle), cités dans l'aide.
   * Reste null si leur lecture échoue : l'aide prend alors une formulation sans chiffre.
   */
  readonly settings = signal<Settings | null>(null);

  constructor() {
    this.loadForecasts();
    this.loadSettings();
  }

  loadForecasts(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.forecastService.getAll().subscribe({
      next: (forecasts) => {
        this.forecasts.set(forecasts);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.forecasts.set([]);
        this.loading.set(false);
        this.loadError.set(getErrorMessage(error));
      },
    });
  }

  /** Échec silencieux : l'aide n'est qu'un complément, elle ne doit pas bloquer la page. */
  private loadSettings(): void {
    this.settingsService.get().subscribe({
      next: (settings) => this.settings.set(settings),
      error: () => this.settings.set(null),
    });
  }

  statusLabel(status: ForecastStatus): string {
    return FORECAST_STATUS_LABELS[status];
  }

  statusBadgeClass(status: ForecastStatus): string {
    return FORECAST_STATUS_BADGES[status];
  }
}
