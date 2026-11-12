import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';

import { AuthService } from '../../../core/auth/auth.service';
import { getErrorMessage } from '../../../shared/models/api-error';
import { Role, ROLE_LABELS, User } from '../../../shared/models/user';
import { notBlank } from '../../../shared/validators/not-blank';
import { UserService } from '../user.service';

/** Mêmes limites que les annotations de validation des DTO du backend (@NotBlank, @Size). */
const USERNAME_MIN = 3;
const USERNAME_MAX = 50;
const FULL_NAME_MAX = 100;
const PASSWORD_MIN = 8;
const PASSWORD_MAX = 72;

/** Données d'ouverture du dialogue : l'utilisateur à modifier, ou null pour une création. */
export interface UserFormDialogData {
  user: User | null;
}

/**
 * Dialogue de création / modification d'un compte.
 * Il enregistre lui-même via UserService : en cas d'erreur, il reste ouvert et affiche
 * le message du backend ; en cas de succès, il se ferme avec `true`.
 */
@Component({
  selector: 'app-user-form-dialog',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatSelectModule,
  ],
  templateUrl: './user-form-dialog.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class UserFormDialog {
  private readonly userService = inject(UserService);
  private readonly authService = inject(AuthService);
  private readonly dialogRef = inject<MatDialogRef<UserFormDialog, boolean>>(MatDialogRef);

  /** Utilisateur modifié ; null en création. */
  readonly editedUser = inject<UserFormDialogData>(MAT_DIALOG_DATA).user;
  readonly isEditMode = this.editedUser !== null;
  /** Le backend refuse (409) qu'un utilisateur change son propre rôle : on ne le propose donc pas. */
  readonly isOwnAccount =
    this.editedUser !== null && this.editedUser.id === this.authService.currentUser()?.id;

  readonly roleOptions = (Object.keys(ROLE_LABELS) as Role[]).map((role) => ({
    label: ROLE_LABELS[role],
    value: role,
  }));
  readonly limits = { USERNAME_MIN, USERNAME_MAX, FULL_NAME_MAX, PASSWORD_MIN, PASSWORD_MAX };

  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  readonly form = inject(NonNullableFormBuilder).group({
    username: [
      { value: this.editedUser?.username ?? '', disabled: this.isEditMode },
      [
        Validators.required,
        notBlank,
        Validators.minLength(USERNAME_MIN),
        Validators.maxLength(USERNAME_MAX),
      ],
    ],
    // En création le mot de passe est obligatoire ; en modification, vide signifie « inchangé ».
    password: ['', this.passwordValidators()],
    fullName: [
      this.editedUser?.fullName ?? '',
      [Validators.required, notBlank, Validators.maxLength(FULL_NAME_MAX)],
    ],
    // Toujours renseigné (valeur par défaut) ; Validators.required le signale comme obligatoire.
    role: [
      { value: this.editedUser?.role ?? ('MAGASINIER' as Role), disabled: this.isOwnAccount },
      Validators.required,
    ],
  });

  save(): void {
    // Formulaire invalide : mat-error affiche déjà les messages (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    // getRawValue() (et non form.value) inclut les champs désactivés : identifiant et rôle.
    const { username, password, fullName, role } = this.form.getRawValue();
    const request = this.editedUser
      ? this.userService.update(this.editedUser.id, { fullName, role, password: password || null })
      : this.userService.create({ username, password, fullName, role });

    this.setSaving(true);
    this.saveError.set(null);
    request.subscribe({
      next: () => {
        // Son propre nom a pu changer : la barre du haut doit afficher la nouvelle valeur.
        if (this.isOwnAccount) {
          this.authService.reloadCurrentUser().subscribe();
        }
        this.dialogRef.close(true);
      },
      error: (error: unknown) => {
        this.setSaving(false);
        this.saveError.set(getErrorMessage(error));
      },
    });
  }

  /**
   * Pendant l'enregistrement, Échap et le clic à l'extérieur ne ferment plus le dialogue :
   * sinon l'élément serait enregistré sans message de confirmation ni rafraîchissement de la liste.
   */
  private setSaving(saving: boolean): void {
    this.saving.set(saving);
    this.dialogRef.disableClose = saving;
  }

  private passwordValidators() {
    const lengthRules = [Validators.minLength(PASSWORD_MIN), Validators.maxLength(PASSWORD_MAX)];
    // Validators.required en plus de notBlank : il affiche l'astérisque « obligatoire » (voir notBlank).
    return this.isEditMode ? lengthRules : [Validators.required, notBlank, ...lengthRules];
  }
}
