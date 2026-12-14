import { CurrencyPipe, DecimalPipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import {
  catchError,
  combineLatest,
  debounceTime,
  distinctUntilChanged,
  map,
  of,
  startWith,
  Subject,
  switchMap,
  tap,
} from 'rxjs';

import {
  ConfirmDialog,
  ConfirmDialogData,
} from '../../shared/components/confirm-dialog/confirm-dialog';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import { Product } from '../../shared/models/product';
import { ToastService } from '../../shared/services/toast.service';
import {
  openStockMovementDialog,
  stockMovementSavedMessage,
} from '../stock/stock-movement-dialog/stock-movement-dialog';
import {
  ProductFormDialog,
  ProductFormDialogData,
} from './product-form-dialog/product-form-dialog';
import { ProductService } from './product.service';

/** Délai d'attente après la dernière frappe avant d'interroger le serveur. */
const SEARCH_DEBOUNCE_MS = 300;

/**
 * Page des produits (deux rôles) : liste filtrable par référence ou nom, mise en évidence
 * des produits sous leur seuil minimum, et accès à la création, la modification et la suppression.
 * Le formulaire lui-même vit dans ProductFormDialog ; chaque ligne ouvre aussi la saisie d'un mouvement de stock.
 */
@Component({
  selector: 'app-products',
  imports: [
    CurrencyPipe,
    DecimalPipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
  ],
  templateUrl: './products.html',
  styleUrl: './products.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Products {
  private readonly productService = inject(ProductService);
  private readonly dialog = inject(MatDialog);
  private readonly toast = inject(ToastService);

  /** Ordre des colonnes affichées par mat-table (la référence est affichée sous le nom, dans la colonne « name »). */
  readonly columns = [
    'name',
    'supplierName',
    'currentStock',
    'minThreshold',
    'packSize',
    'leadTimeDays',
    'unitPrice',
    'vatRate',
    'actions',
  ];

  readonly searchControl = new FormControl('', { nonNullable: true });
  readonly products = signal<Product[]>([]);
  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);
  /** Recherche réellement envoyée au serveur : distingue « aucun produit » de « aucun résultat ». */
  readonly appliedSearch = signal('');

  /** Demande de rechargement avec la recherche courante (après création, modification, suppression). */
  private readonly reload$ = new Subject<void>();

  constructor() {
    const search$ = this.searchControl.valueChanges.pipe(
      debounceTime(SEARCH_DEBOUNCE_MS),
      map((text) => text.trim()),
      // Pas de nouvel appel si seuls des espaces ont été ajoutés ou si le texte n'a pas changé.
      distinctUntilChanged(),
      startWith(''),
    );

    // switchMap annule la requête précédente encore en cours : une réponse lente
    // à une ancienne recherche ne peut donc pas écraser le résultat de la plus récente.
    combineLatest([search$, this.reload$.pipe(startWith(undefined))])
      .pipe(
        map(([search]) => search),
        tap((search) => this.startLoading(search)),
        switchMap((search) =>
          this.productService.getAll(search).pipe(
            catchError((error: unknown) => {
              this.loadError.set(getErrorMessage(error));
              return of([]);
            }),
          ),
        ),
        // Désabonnement automatique quand on quitte la page.
        takeUntilDestroyed(),
      )
      .subscribe((products) => {
        this.products.set(products);
        this.loading.set(false);
      });
  }

  reload(): void {
    this.reload$.next();
  }

  clearSearch(): void {
    this.searchControl.setValue('');
  }

  openCreate(): void {
    this.openForm(null, 'Produit créé.');
  }

  openEdit(product: Product): void {
    this.openForm(product, 'Produit modifié.');
  }

  /** Le produit est présélectionné ; la liste est rechargée pour afficher le nouveau stock. */
  openStockMovement(product: Product): void {
    openStockMovementDialog(this.dialog, { product }).subscribe((movement) => {
      if (movement) {
        this.toast.success(stockMovementSavedMessage(movement));
        this.reload();
      }
    });
  }

  confirmDelete(product: Product): void {
    const data: ConfirmDialogData = {
      title: 'Supprimer un produit',
      message: `Voulez-vous vraiment supprimer le produit « ${product.name} » (${product.sku}) ?`,
      confirmLabel: 'Supprimer',
    };
    this.dialog
      .open(ConfirmDialog, { data })
      .afterClosed()
      .subscribe((confirmed) => {
        if (confirmed) {
          this.deleteProduct(product);
        }
      });
  }

  private startLoading(search: string): void {
    this.appliedSearch.set(search);
    this.loadError.set(null);
    this.loading.set(true);
  }

  private openForm(product: Product | null, successMessage: string): void {
    const data: ProductFormDialogData = { product };
    this.dialog
      .open(ProductFormDialog, { data, width: '34rem' })
      .afterClosed()
      .subscribe((saved) => {
        // Le dialogue se ferme avec `true` uniquement après un enregistrement réussi.
        if (saved) {
          this.toast.success(successMessage);
          this.reload();
        }
      });
  }

  private deleteProduct(product: Product): void {
    this.productService.delete(product.id).subscribe({
      next: () => {
        this.toast.success('Produit supprimé.');
        this.reload();
      },
      error: (error: unknown) => this.toast.error(error),
    });
  }
}
