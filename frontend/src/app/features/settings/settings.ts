import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { map } from 'rxjs';

import { PageHeader } from '../../shared/components/page-header/page-header';
import { ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import {
  sameSettings,
  SettingKey,
  settingErrorMessage,
  settingExample,
  Settings,
  SETTINGS_LIMITS,
  SettingsRequest,
  toSettingsRequest,
} from '../../shared/models/settings';
import { ToastService } from '../../shared/services/toast.service';
import { integer, maxDecimals } from '../../shared/validators/number-validators';
import { SettingsService } from './settings.service';

const L = SETTINGS_LIMITS;

/**
 * Page « Paramètres » (réservée au RESPONSABLE) : réglage des quatre paramètres de gestion
 * (seuil d'approbation, marge « À commander », jours de couverture, seuil de hausse inhabituelle).
 * Le serveur les applique immédiatement ; la page ne fait qu'afficher, valider et envoyer les valeurs.
 */
@Component({
  selector: 'app-settings',
  imports: [
    DatePipe,
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    ErrorState,
    LoadingState,
    PageHeader,
  ],
  templateUrl: './settings.html',
  styleUrl: './settings.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SettingsPage {
  private readonly settingsService = inject(SettingsService);
  private readonly toast = inject(ToastService);

  readonly limits = L;

  /** Dernière version enregistrée sur le serveur : référence pour « inchangé » et « Annuler les modifications ». */
  readonly settings = signal<Settings | null>(null);
  readonly loading = signal(false);
  /** Message affiché à la place du formulaire si le chargement a échoué. */
  readonly loadError = signal<string | null>(null);
  readonly saving = signal(false);
  /** Message d'erreur du serveur après un enregistrement refusé, affiché en tête du formulaire. */
  readonly saveError = signal<string | null>(null);

  private readonly formBuilder = inject(NonNullableFormBuilder);
  // Validateurs identiques aux bornes du backend. Validators.required affiche aussi l'astérisque.
  readonly form = this.formBuilder.group({
    approvalThreshold: this.formBuilder.control<number | null>(null, [
      Validators.required,
      Validators.min(L.APPROVAL_THRESHOLD_MIN),
      Validators.max(L.APPROVAL_THRESHOLD_MAX),
      maxDecimals(L.APPROVAL_THRESHOLD_DECIMALS),
    ]),
    orderMarginDays: this.formBuilder.control<number | null>(null, [
      Validators.required,
      integer,
      Validators.min(L.ORDER_MARGIN_DAYS_MIN),
      Validators.max(L.ORDER_MARGIN_DAYS_MAX),
    ]),
    coverageDays: this.formBuilder.control<number | null>(null, [
      Validators.required,
      integer,
      Validators.min(L.COVERAGE_DAYS_MIN),
      Validators.max(L.COVERAGE_DAYS_MAX),
    ]),
    unusualConsumptionRatio: this.formBuilder.control<number | null>(null, [
      Validators.required,
      Validators.min(L.UNUSUAL_RATIO_MIN),
      Validators.max(L.UNUSUAL_RATIO_MAX),
      maxDecimals(L.UNUSUAL_RATIO_DECIMALS),
    ]),
  });

  /*
   * Valeurs et validité du formulaire sous forme de signaux : le bouton « Enregistrer » se met à jour
   * à chaque frappe, y compris en OnPush. toSignal se désabonne seul à la destruction de la page.
   */
  private readonly formValue = toSignal(
    this.form.valueChanges.pipe(map(() => this.form.getRawValue())),
    { initialValue: this.form.getRawValue() },
  );
  private readonly formValid = toSignal(
    this.form.statusChanges.pipe(map((status) => status === 'VALID')),
    { initialValue: this.form.valid },
  );

  /** Vrai si au moins une valeur saisie diffère de la version enregistrée. */
  readonly hasChanges = computed(() => {
    const saved = this.settings();
    return saved !== null && !sameSettings(toSettingsRequest(saved), this.formValue());
  });
  readonly canSave = computed(() => this.hasChanges() && this.formValid() && !this.saving());

  /**
   * Exemple chiffré de chaque réglage, recalculé à chaque frappe : il montre l'effet concret de la valeur
   * saisie. Pas d'exemple pour une saisie vide ou invalide (le message d'erreur prend sa place).
   */
  readonly examples = computed(() => {
    const value = this.formValue();
    const exampleFor = (key: SettingKey): string | null => {
      const current = value[key];
      return current !== null && this.form.controls[key].valid
        ? settingExample(key, current)
        : null;
    };
    return {
      approvalThreshold: exampleFor('approvalThreshold'),
      orderMarginDays: exampleFor('orderMarginDays'),
      coverageDays: exampleFor('coverageDays'),
      unusualConsumptionRatio: exampleFor('unusualConsumptionRatio'),
    };
  });

  constructor() {
    this.loadSettings();
  }

  /** Message d'erreur d'un champ, en phrase complète (null si le champ est valide). */
  errorMessage(key: SettingKey): string | null {
    return settingErrorMessage(key, this.form.controls[key].errors);
  }

  loadSettings(): void {
    this.loading.set(true);
    this.loadError.set(null);
    this.settingsService.get().subscribe({
      next: (settings) => {
        this.showSaved(settings);
        this.loading.set(false);
      },
      error: (error: unknown) => {
        this.loading.set(false);
        this.loadError.set(getErrorMessage(error));
      },
    });
  }

  /** Remet dans le formulaire les dernières valeurs enregistrées. */
  discardChanges(): void {
    const saved = this.settings();
    if (saved) {
      this.form.reset(toSettingsRequest(saved));
    }
    this.saveError.set(null);
  }

  save(): void {
    // Garde-fou : le bouton est déjà désactivé dans ces cas (Entrée dans un champ ne soumet pas non plus).
    if (!this.canSave()) {
      return;
    }
    this.saving.set(true);
    this.saveError.set(null);
    this.settingsService.update(this.buildRequest()).subscribe({
      next: (settings) => {
        this.showSaved(settings);
        this.saving.set(false);
        this.toast.success('Paramètres enregistrés.');
      },
      error: (error: unknown) => {
        this.saving.set(false);
        this.saveError.set(getErrorMessage(error));
      },
    });
  }

  /**
   * Retient la version du serveur et la recopie dans le formulaire : après un enregistrement,
   * on affiche donc les valeurs réellement enregistrées et la nouvelle ligne « Dernière modification ».
   */
  private showSaved(settings: Settings): void {
    this.settings.set(settings);
    this.form.reset(toSettingsRequest(settings));
  }

  private buildRequest(): SettingsRequest {
    const { approvalThreshold, orderMarginDays, coverageDays, unusualConsumptionRatio } =
      this.form.getRawValue();
    // Les « ! » sont sûrs : save() n'envoie qu'un formulaire valide, donc sans champ vide.
    return {
      approvalThreshold: approvalThreshold!,
      orderMarginDays: orderMarginDays!,
      coverageDays: coverageDays!,
      unusualConsumptionRatio: unusualConsumptionRatio!,
    };
  }
}
