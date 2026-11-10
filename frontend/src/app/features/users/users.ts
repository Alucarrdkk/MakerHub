import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatTableModule } from '@angular/material/table';

import { AuthService } from '../../core/auth/auth.service';
import { ConfirmDialog, ConfirmDialogData } from '../../shared/components/confirm-dialog/confirm-dialog';
import { Role, ROLE_LABELS, User } from '../../shared/models/user';
import { NotificationService } from '../../shared/services/notification.service';
import { UserFormDialog, UserFormDialogData } from './user-form-dialog/user-form-dialog';
import { UserService } from './user.service';

/**
 * Page de gestion des comptes (réservée au RESPONSABLE) :
 * liste des utilisateurs, et accès à la création, la modification et la suppression.
 * Le formulaire lui-même vit dans UserFormDialog.
 */
@Component({
  selector: 'app-users',
  imports: [MatButtonModule, MatIconModule, MatProgressBarModule, MatTableModule],
  templateUrl: './users.html',
  styleUrl: './users.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Users {
  private readonly userService = inject(UserService);
  private readonly dialog = inject(MatDialog);
  private readonly notification = inject(NotificationService);

  readonly currentUser = inject(AuthService).currentUser;
  /** Ordre des colonnes affichées par mat-table. */
  readonly columns = ['username', 'fullName', 'role', 'actions'];

  readonly users = signal<User[]>([]);
  readonly loading = signal(false);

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
          this.notification.success(successMessage);
          this.loadUsers();
        }
      });
  }

  private loadUsers(): void {
    this.loading.set(true);
    this.userService.getAll().subscribe({
      next: (users) => {
        this.users.set(users);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.notification.error(error);
      },
    });
  }

  private deleteUser(user: User): void {
    this.userService.delete(user.id).subscribe({
      next: () => {
        this.notification.success('Utilisateur supprimé.');
        this.loadUsers();
      },
      error: (error: unknown) => this.notification.error(error),
    });
  }
}
