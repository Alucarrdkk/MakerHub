import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatExpansionModule } from '@angular/material/expansion';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { RouterLink } from '@angular/router';

import { getErrorMessage } from '../../shared/models/api-error';
import {
  countForecasts,
  filterForecasts,
  Forecast,
  FORECAST_STATUS_LABELS,
  ForecastScope,
  ForecastStatus,
  stockoutDelayLabel,
} from '../../shared/models/forecast';
import { ForecastService } from './forecast.service';

/**
 * Variante de pastille (styles.scss) de chaque statut : du rouge plein pour la rupture au neutre pour OK,
 * pour que l'urgence se lise d'un coup d'œil tout en restant distinguable sans la couleur (libellé).
 */
const STATUS_BADGE_CLASSES: Record<ForecastStatus, string> = {
  OUT_OF_STOCK: 'badge--error-strong',
  CRITICAL: 'badge--error',
  TO_ORDER: 'badge--warning',
  OK: '',
};

/**
 * Page « Prévisions de rupture » (deux rôles), en lecture seule : compteurs de synthèse,
 * tableau des produits dans l'ordre d'urgence fourni par le backend, et aide sur les formules.
 * Tous les calculs sont faits par le serveur ; la page se contente d'afficher et de filtrer.
 */
@Component({
  selector: 'app-forecasts',
  imports: [
    DatePipe,
    DecimalPipe,
    MatButtonModule,
    MatButtonToggleModule,
    MatExpansionModule,
    MatIconModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    RouterLink,
  ],
  templateUrl: './forecasts.html',
  styleUrl: './forecasts.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Forecasts {
  private readonly forecastService = inject(ForecastService);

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

  constructor() {
    this.loadForecasts();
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

  statusLabel(status: ForecastStatus): string {
    return FORECAST_STATUS_LABELS[status];
  }

  statusBadgeClass(status: ForecastStatus): string {
    return STATUS_BADGE_CLASSES[status];
  }

  stockoutDelay(forecast: Forecast): string {
    return stockoutDelayLabel(forecast);
  }
}
