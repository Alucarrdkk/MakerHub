import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';

import {
  ConfirmDialog,
  ConfirmDialogData,
} from '../../shared/components/confirm-dialog/confirm-dialog';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import { Supplier } from '../../shared/models/supplier';
import { ToastService } from '../../shared/services/toast.service';
import {
  SupplierFormDialog,
  SupplierFormDialogData,
} from './supplier-form-dialog/supplier-form-dialog';
import { SupplierService } from './supplier.service';

/**
 * Page des fournisseurs (deux rôles) : liste, et accès à la création, la modification
 * et la suppression. Le formulaire lui-même vit dans SupplierFormDialog.
 */
@Component({
  selector: 'app-suppliers',
  imports: [
    MatButtonModule,
    MatIconModule,
    MatProgressBarModule,
    MatTableModule,
    MatTooltipModule,
    EmptyState,
    ErrorState,
    LoadingState,
    PageHeader,
  ],
  templateUrl: './suppliers.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Suppliers {
  private readonly supplierService = inject(SupplierService);
  private readonly dialog = inject(MatDialog);
  private readonly toast = inject(ToastService);

  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = ['name', 'email', 'phone', 'leadTimeDays', 'actions'];

  readonly suppliers = signal<Supplier[]>([]);
  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);

  constructor() {
    this.loadSuppliers();
  }

  openCreate(): void {
    this.openForm(null, 'Fournisseur créé.');
  }

  openEdit(supplier: Supplier): void {
    this.openForm(supplier, 'Fournisseur modifié.');
  }

  confirmDelete(supplier: Supplier): void {
    const data: ConfirmDialogData = {
      title: 'Supprimer un fournisseur',
      message: `Voulez-vous vraiment supprimer le fournisseur « ${supplier.name} » ?`,
      confirmLabel: 'Supprimer',
    };
    this.dialog
      .open(ConfirmDialog, { data })
      .afterClosed()
      .subscribe((confirmed) => {
        if (confirmed) {
          this.deleteSupplier(supplier);
        }
      });
  }

  loadSuppliers(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.supplierService.getAll().subscribe({
      next: (suppliers) => {
        this.suppliers.set(suppliers);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.suppliers.set([]);
        this.loading.set(false);
        this.loadError.set(getErrorMessage(error));
      },
    });
  }

  private openForm(supplier: Supplier | null, successMessage: string): void {
    const data: SupplierFormDialogData = { supplier };
    this.dialog
      .open(SupplierFormDialog, { data, width: '28rem' })
      .afterClosed()
      .subscribe((saved) => {
        // Le dialogue se ferme avec `true` uniquement après un enregistrement réussi.
        if (saved) {
          this.toast.success(successMessage);
          this.loadSuppliers();
        }
      });
  }

  private deleteSupplier(supplier: Supplier): void {
    // Un fournisseur encore lié à des produits est refusé par le backend (409) :
    // son message explicatif est affiché tel quel par le message d'erreur.
    this.supplierService.delete(supplier.id).subscribe({
      next: () => {
        this.toast.success('Fournisseur supprimé.');
        this.loadSuppliers();
      },
      error: (error: unknown) => this.toast.error(error),
    });
  }
}
