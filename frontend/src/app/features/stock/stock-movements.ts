import { DatePipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatPaginatorModule, PageEvent } from '@angular/material/paginator';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { catchError, distinctUntilChanged, filter, map, of, switchMap, tap } from 'rxjs';

import { PageHeader } from '../../shared/components/page-header/page-header';
import {
  asProduct,
  ProductPicker,
  ProductPickerValue,
} from '../../shared/components/product-picker/product-picker';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import { Page } from '../../shared/models/page';
import { Product } from '../../shared/models/product';
import {
  STOCK_MOVEMENT_TYPE_LABELS,
  StockMovement,
  StockMovementFilter,
  StockMovementType,
} from '../../shared/models/stock-movement';
import { ToastService } from '../../shared/services/toast.service';
import { ProductService } from '../products/product.service';
import {
  openStockMovementDialog,
  stockMovementSavedMessage,
} from './stock-movement-dialog/stock-movement-dialog';
import { StockMovementService } from './stock-movement.service';

const DEFAULT_PAGE_SIZE = 20;

/** Valeur du filtre de type : 'ALL' pour « Tous », sinon le type envoyé au serveur. */
type TypeFilter = StockMovementType | 'ALL';

/** Page affichée quand le chargement a échoué : le tableau se vide et le message d'erreur prend sa place. */
const EMPTY_PAGE: Page<StockMovement> = {
  content: [],
  page: 0,
  size: DEFAULT_PAGE_SIZE,
  totalElements: 0,
  totalPages: 0,
};

/**
 * Page « Mouvements de stock » (deux rôles) : historique paginé par le serveur, filtrable par produit
 * et par type, et accès à la saisie d'un nouveau mouvement. La saisie elle-même vit dans StockMovementDialog.
 * Aucune action de modification ni de suppression : l'historique garantit la traçabilité du stock.
 */
@Component({
  selector: 'app-stock-movements',
  imports: [
    DatePipe,
    DecimalPipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatButtonToggleModule,
    MatIconModule,
    MatPaginatorModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
    ProductPicker,
  ],
  templateUrl: './stock-movements.html',
  styleUrl: './stock-movements.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StockMovements {
  private readonly stockMovementService = inject(StockMovementService);
  private readonly productService = inject(ProductService);
  private readonly dialog = inject(MatDialog);
  private readonly toast = inject(ToastService);

  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = [
    'createdAt',
    'product',
    'type',
    'quantity',
    'stockAfter',
    'reason',
    'createdByName',
  ];
  readonly pageSizeOptions = [10, 20, 50];

  readonly productFilter = new FormControl<ProductPickerValue>(null);
  readonly typeFilter = new FormControl<TypeFilter>('ALL', { nonNullable: true });
  /** Produits proposés par le filtre. */
  readonly products = signal<Product[]>([]);

  /** Critères de la requête en cours : tout changement relance le chargement (voir le constructeur). */
  readonly query = signal<StockMovementFilter>({
    productId: null,
    type: null,
    page: 0,
    size: DEFAULT_PAGE_SIZE,
  });
  readonly hasActiveFilter = computed(
    () => this.query().productId !== null || this.query().type !== null,
  );

  readonly movements = signal<StockMovement[]>([]);
  readonly totalElements = signal(0);
  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);

  constructor() {
    this.loadProducts();
    this.watchFilters();

    // switchMap annule la requête précédente encore en cours : une réponse lente
    // à d'anciens critères ne peut donc pas écraser le résultat des plus récents.
    toObservable(this.query)
      .pipe(
        tap(() => this.startLoading()),
        switchMap((query) =>
          this.stockMovementService.getPage(query).pipe(
            catchError((error: unknown) => {
              this.loadError.set(getErrorMessage(error));
              return of(EMPTY_PAGE);
            }),
          ),
        ),
        // Désabonnement automatique quand on quitte la page.
        takeUntilDestroyed(),
      )
      .subscribe((page) => {
        this.movements.set(page.content);
        this.totalElements.set(page.totalElements);
        this.loading.set(false);
      });
  }

  /** Recharge avec les mêmes critères : un nouvel objet suffit à relancer la requête. */
  reload(): void {
    this.query.update((query) => ({ ...query }));
  }

  typeLabel(type: StockMovementType): string {
    return STOCK_MOVEMENT_TYPE_LABELS[type];
  }

  onPage(event: PageEvent): void {
    this.query.update((query) => ({ ...query, page: event.pageIndex, size: event.pageSize }));
  }

  /** Le produit et le type filtrés sont présélectionnés : on saisit souvent pour ce qu'on est en train de consulter. */
  openCreate(): void {
    const type = this.query().type ?? undefined;
    openStockMovementDialog(this.dialog, {
      product: asProduct(this.productFilter.value),
      type,
    }).subscribe((movement) => {
      if (movement) {
        this.toast.success(stockMovementSavedMessage(movement));
        // Retour à la première page, où apparaît le mouvement le plus récent.
        this.query.update((query) => ({ ...query, page: 0 }));
      }
    });
  }

  private watchFilters(): void {
    this.productFilter.valueChanges
      .pipe(
        // Pendant la frappe, la valeur est du texte : on attend qu'un produit soit choisi ou le champ vidé.
        filter((value) => typeof value !== 'string'),
        map((value) => asProduct(value)?.id ?? null),
        distinctUntilChanged(),
        takeUntilDestroyed(),
      )
      .subscribe((productId) => this.applyFilter({ productId }));

    this.typeFilter.valueChanges
      .pipe(takeUntilDestroyed())
      .subscribe((type) => this.applyFilter({ type: type === 'ALL' ? null : type }));
  }

  /** Changer un filtre revient à la première page : l'ancienne page n'existe peut-être plus. */
  private applyFilter(change: Partial<StockMovementFilter>): void {
    this.query.update((query) => ({ ...query, ...change, page: 0 }));
  }

  private startLoading(): void {
    this.loadError.set(null);
    this.loading.set(true);
  }

  private loadProducts(): void {
    this.productService.getAll().subscribe({
      next: (products) => this.products.set(products),
      // L'historique reste consultable sans la liste des produits : un message d'erreur suffit.
      error: (error: unknown) => this.toast.error(error),
    });
  }
}
