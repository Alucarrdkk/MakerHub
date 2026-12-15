import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';

import { getErrorMessage } from '../../../shared/models/api-error';
import { LEAD_TIME_MAX, LEAD_TIME_MIN } from '../../../shared/models/product';
import { Supplier, SupplierRequest } from '../../../shared/models/supplier';
import { integer } from '../../../shared/validators/number-validators';
import { notBlank } from '../../../shared/validators/not-blank';
import { SupplierService } from '../supplier.service';

/** Mêmes limites que les annotations de validation du DTO du backend. */
const NAME_MAX = 100;
const EMAIL_MAX = 150;
const PHONE_MAX = 30;

/** Données d'ouverture du dialogue : le fournisseur à modifier, ou null pour une création. */
export interface SupplierFormDialogData {
  supplier: Supplier | null;
}

/**
 * Dialogue de création / modification d'un fournisseur.
 * Il enregistre lui-même via SupplierService : en cas d'erreur (ex. nom déjà utilisé), il reste
 * ouvert et affiche le message du backend ; en cas de succès, il se ferme avec `true`.
 */
@Component({
  selector: 'app-supplier-form-dialog',
  imports: [
    ReactiveFormsModule,
    MatButtonModule,
    MatDialogModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
  ],
  templateUrl: './supplier-form-dialog.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SupplierFormDialog {
  private readonly supplierService = inject(SupplierService);
  private readonly dialogRef = inject<MatDialogRef<SupplierFormDialog, boolean>>(MatDialogRef);

  /** Fournisseur modifié ; null en création. */
  readonly editedSupplier = inject<SupplierFormDialogData>(MAT_DIALOG_DATA).supplier;
  readonly isEditMode = this.editedSupplier !== null;
  readonly limits = { NAME_MAX, EMAIL_MAX, PHONE_MAX, LEAD_TIME_MIN, LEAD_TIME_MAX };

  readonly saving = signal(false);
  readonly saveError = signal<string | null>(null);

  private readonly formBuilder = inject(NonNullableFormBuilder);
  readonly form = this.formBuilder.group({
    // Validators.required en plus de notBlank : il affiche l'astérisque « obligatoire » (voir notBlank).
    name: [
      this.editedSupplier?.name ?? '',
      [Validators.required, notBlank, Validators.maxLength(NAME_MAX)],
    ],
    // E-mail et téléphone sont facultatifs : seules la longueur et le format sont contrôlés.
    email: [this.editedSupplier?.email ?? '', [Validators.email, Validators.maxLength(EMAIL_MAX)]],
    phone: [this.editedSupplier?.phone ?? '', [Validators.maxLength(PHONE_MAX)]],
    // number | null : le champ est vide tant que l'utilisateur n'a rien saisi en création.
    leadTimeDays: this.formBuilder.control<number | null>(
      this.editedSupplier?.leadTimeDays ?? null,
      [Validators.required, integer, Validators.min(LEAD_TIME_MIN), Validators.max(LEAD_TIME_MAX)],
    ),
  });

  save(): void {
    // Formulaire invalide : mat-error affiche déjà les messages (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    const request = this.buildRequest();
    const call = this.editedSupplier
      ? this.supplierService.update(this.editedSupplier.id, request)
      : this.supplierService.create(request);

    this.setSaving(true);
    this.saveError.set(null);
    call.subscribe({
      next: () => this.dialogRef.close(true),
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

  /**
   * Les champs facultatifs laissés vides sont envoyés à null (et non ""), comme le backend
   * les stocke et les renvoie. Les espaces autour sont retirés : le backend le fait aussi, mais c'est
   * ce nettoyage qui permet de reconnaître un e-mail ou un téléphone composé uniquement d'espaces.
   */
  private buildRequest(): SupplierRequest {
    const { name, email, phone, leadTimeDays } = this.form.getRawValue();
    return {
      name: name.trim(),
      email: email.trim() || null,
      phone: phone.trim() || null,
      // Non null ici : Validators.required a été vérifié par save().
      leadTimeDays: leadTimeDays!,
    };
  }
}
