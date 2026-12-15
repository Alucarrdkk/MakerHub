import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';

import { AuthService } from '../../core/auth/auth.service';
import {
  ConfirmDialog,
  ConfirmDialogData,
} from '../../shared/components/confirm-dialog/confirm-dialog';
import { PageHeader } from '../../shared/components/page-header/page-header';
import { EmptyState, ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import { Role, ROLE_LABELS, User } from '../../shared/models/user';
import { ToastService } from '../../shared/services/toast.service';
import { UserFormDialog, UserFormDialogData } from './user-form-dialog/user-form-dialog';
import { UserService } from './user.service';

/**
 * Page de gestion des comptes (réservée au RESPONSABLE) :
 * liste des utilisateurs, et accès à la création, la modification et la suppression.
 * Le formulaire lui-même vit dans UserFormDialog.
 */
@Component({
  selector: 'app-users',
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
  templateUrl: './users.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Users {
  private readonly userService = inject(UserService);
  private readonly dialog = inject(MatDialog);
  private readonly toast = inject(ToastService);

  readonly currentUser = inject(AuthService).currentUser;
  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = ['username', 'fullName', 'role', 'actions'];

  readonly users = signal<User[]>([]);
  readonly loading = signal(false);
  /** Message affiché à la place du tableau si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);

  constructor() {
    this.loadUsers();
  }

  openCreate(): void {
    this.openForm(null, 'Utilisateur créé.');
  }

  openEdit(user: User): void {
    this.openForm(user, 'Utilisateur modifié.');
  }

  confirmDelete(user: User): void {
    const data: ConfirmDialogData = {
      title: 'Supprimer un utilisateur',
      message: `Voulez-vous vraiment supprimer le compte « ${user.username} » ?`,
      confirmLabel: 'Supprimer',
    };
    this.dialog
      .open(ConfirmDialog, { data })
      .afterClosed()
      .subscribe((confirmed) => {
        if (confirmed) {
          this.deleteUser(user);
        }
      });
  }

  roleLabel(role: Role): string {
    return ROLE_LABELS[role];
  }

  private openForm(user: User | null, successMessage: string): void {
    const data: UserFormDialogData = { user };
    this.dialog
      .open(UserFormDialog, { data, width: '28rem' })
      .afterClosed()
      .subscribe((saved) => {
        // Le dialogue se ferme avec `true` uniquement après un enregistrement réussi.
        if (saved) {
          this.toast.success(successMessage);
          this.loadUsers();
        }
      });
  }

  loadUsers(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.userService.getAll().subscribe({
      next: (users) => {
        this.users.set(users);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.users.set([]);
        this.loading.set(false);
        this.loadError.set(getErrorMessage(error));
      },
    });
  }

  private deleteUser(user: User): void {
    this.userService.delete(user.id).subscribe({
      next: () => {
        this.toast.success('Utilisateur supprimé.');
        this.loadUsers();
      },
      error: (error: unknown) => this.toast.error(error),
    });
  }
}
