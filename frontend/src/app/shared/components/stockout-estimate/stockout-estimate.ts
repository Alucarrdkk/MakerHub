import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { Forecast, stockoutDelayLabel } from '../../models/forecast';

/**
 * Rupture estimée d'un produit : « Aujourd'hui » en rouge s'il est déjà en rupture, sinon la date
 * et le délai en toutes lettres en dessous. Partagé par la page « Prévisions » et le tableau de bord
 * pour que la même prévision s'affiche partout de la même façon.
 */
@Component({
  selector: 'app-stockout-estimate',
  imports: [DatePipe],
  template: `
    @if (forecast().status === 'OUT_OF_STOCK') {
      <strong class="stockout-now">{{ delay() }}</strong>
    } @else {
      @if (forecast().estimatedStockoutDate; as date) {
        {{ date | date: 'dd/MM/yyyy' }}
      } @else {
        <span class="muted">—</span>
      }
      <div class="detail">{{ delay() }}</div>
    }
  `,
  styles: `
    .stockout-now {
      font-weight: var(--app-weight-semibold);
      color: var(--app-error);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StockoutEstimate {
  readonly forecast = input.required<Forecast>();

  protected readonly delay = computed(() => stockoutDelayLabel(this.forecast()));
}
