import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { map } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { CompanyStore } from '../../../core/company.store';
import { ErrorState, LoadingState } from '../../../shared/components/states/states';
import { getErrorMessage } from '../../../shared/models/api-error';
import {
  Company,
  COMPANY_LIMITS,
  CompanyField,
  companyErrorMessage,
  sameCompany,
  toCompanyFormValue,
  toCompanyRequest,
} from '../../../shared/models/company';
import { ToastService } from '../../../shared/services/toast.service';
import { notBlank } from '../../../shared/validators/not-blank';
import { CompanyService } from '../../../core/company.service';

const L = COMPANY_LIMITS;

/**
 * Carte « Entreprise » de la page Paramètres : fiche de l'entreprise cliente (nom, adresse, TVA, contact),
 * reprise sur les bons de commande envoyés aux fournisseurs.
 *
 * Elle a son propre formulaire et son propre bouton « Enregistrer » : la fiche et les paramètres de gestion
 * sont deux ressources distinctes côté serveur (PUT /api/company et PUT /api/settings). Un seul bouton pour
 * les deux donnerait des enregistrements à moitié réussis, difficiles à expliquer à l'utilisateur.
 * Seul le responsable la modifie (le serveur renvoie 403 sinon) : pour un autre rôle, elle reste en lecture seule.
 */
@Component({
  selector: 'app-company-card',
  imports: [
    DatePipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    ErrorState,
    LoadingState,
  ],
  templateUrl: './company-card.html',
  styleUrl: './company-card.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CompanyCard {
  private readonly companyService = inject(CompanyService);
  private readonly companyStore = inject(CompanyStore);
  private readonly toast = inject(ToastService);

  readonly canEdit = inject(AuthService).isResponsable;

  /** Dernière version enregistrée : référence pour « inchangé » et « Annuler les modifications ». */
  readonly company = signal<Company | null>(null);
  readonly loading = signal(false);
  readonly loadError = signal<string | null>(null);
  readonly saving = signal(false);
  /** Message du serveur après un enregistrement refusé, affiché en tête du formulaire. */
  readonly saveError = signal<string | null>(null);

  private readonly formBuilder = inject(NonNullableFormBuilder);
  // Mêmes limites que le backend. Seul le nom est obligatoire (required affiche aussi l'astérisque).
  readonly form = this.formBuilder.group({
    name: ['', [Validators.required, notBlank, Validators.maxLength(L.name)]],
    addressLine: ['', Validators.maxLength(L.addressLine)],
    postalCode: ['', Validators.maxLength(L.postalCode)],
    city: ['', Validators.maxLength(L.city)],
    country: ['', Validators.maxLength(L.country)],
    vatNumber: ['', Validators.maxLength(L.vatNumber)],
    email: ['', [Validators.email, Validators.maxLength(L.email)]],
    phone: ['', Validators.maxLength(L.phone)],
  });

  // Valeurs et validité en signaux : le bouton « Enregistrer » suit chaque frappe, même en OnPush.
  private readonly formValue = toSignal(
    this.form.valueChanges.pipe(map(() => this.form.getRawValue())),
    { initialValue: this.form.getRawValue() },
  );
  private readonly formValid = toSignal(
    this.form.statusChanges.pipe(map((status) => status === 'VALID')),
    { initialValue: this.form.valid },
  );

  readonly hasChanges = computed(() => {
    const saved = this.company();
    return saved !== null && !sameCompany(saved, this.formValue());
  });
  readonly canSave = computed(
    () => this.canEdit() && this.hasChanges() && this.formValid() && !this.saving(),
  );

  constructor() {
    this.load();
  }

  /** Message d'erreur d'un champ, en phrase complète (null si le champ est valide). */
  errorMessage(field: CompanyField): string | null {
    return companyErrorMessage(field, this.form.controls[field].errors);
  }

  load(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.companyService.get().subscribe({
      next: (company) => {
        this.showSaved(company);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.loadError.set(getErrorMessage(error));
      },
    });
  }

  /** Remet dans le formulaire la dernière version enregistrée. */
  discardChanges(): void {
    const saved = this.company();
    if (saved) {
      this.form.reset(toCompanyFormValue(saved));
    }
    this.saveError.set(null);
  }

  save(): void {
    // Garde-fou : le bouton est déjà désactivé dans ces cas.
    if (!this.canSave()) {
      return;
    }
    this.saving.set(true);
    this.saveError.set(null);
    this.companyService.update(toCompanyRequest(this.form.getRawValue())).subscribe({
      next: (company) => {
        this.showSaved(company);
        // La barre latérale affiche aussitôt le nouveau nom, sans relire la fiche.
        this.companyStore.setName(company.name);
        this.saving.set(false);
        this.toast.success("Fiche de l'entreprise enregistrée.");
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.saveError.set(getErrorMessage(error));
      },
    });
  }

  /**
   * Retient la version du serveur et la recopie dans le formulaire (valeurs réellement enregistrées,
   * nouvelle ligne « Dernière modification »). Sans droit de modification, les champs restent désactivés.
   */
  private showSaved(company: Company): void {
    this.company.set(company);
    this.form.reset(toCompanyFormValue(company));
    if (!this.canEdit()) {
      this.form.disable();
    }
  }
}
