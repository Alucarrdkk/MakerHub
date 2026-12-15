import { DatePipe } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatRadioModule } from '@angular/material/radio';
import { map } from 'rxjs';

import { PageHeader } from '../../shared/components/page-header/page-header';
import { ErrorState, LoadingState } from '../../shared/components/states/states';
import { getErrorMessage } from '../../shared/models/api-error';
import { AiProvider, AssistantProviderInfo } from '../../shared/models/assistant';
import {
  aiProviderExample,
  NumericSettingKey,
  sameSettings,
  SettingKey,
  settingErrorMessage,
  settingExample,
  Settings,
  SETTINGS_LIMITS,
  SettingsRequest,
  toSettingsRequest,
  unavailableAiChoiceWarning,
} from '../../shared/models/settings';
import { ToastService } from '../../shared/services/toast.service';
import { integer, maxDecimals } from '../../shared/validators/number-validators';
import { AssistantService } from '../assistant/assistant.service';
import { AiUsageCard } from './ai-usage-card/ai-usage-card';
import { CompanyCard } from './company-card/company-card';
import { SettingsService } from './settings.service';

const L = SETTINGS_LIMITS;

/**
 * Page « Paramètres » (réservée au RESPONSABLE) : fiche de l'entreprise (carte CompanyCard, enregistrée à part),
 * réglage des paramètres de gestion (seuil d'approbation, marge « À commander », jours de couverture,
 * seuil de hausse inhabituelle) et du fournisseur d'IA, puis coût de l'IA (carte AiUsageCard, lecture seule).
 * Le serveur les applique immédiatement ; la page ne fait qu'afficher, valider et envoyer les valeurs.
 *
 * La liste des fournisseurs d'IA (avec ou sans clé) vient de /api/assistant/status, chargé en même
 * temps que les paramètres. S'il échoue, seul le choix du fournisseur est indisponible : le champ est
 * désactivé (le fournisseur en vigueur est renvoyé tel quel) et les autres réglages restent modifiables.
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
    MatRadioModule,
    AiUsageCard,
    CompanyCard,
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
  private readonly assistantService = inject(AssistantService);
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

  /** Fournisseurs d'IA proposés ; null tant qu'ils ne sont pas chargés (ou si leur lecture a échoué). */
  readonly aiProviders = signal<AssistantProviderInfo[] | null>(null);
  /** Message affiché dans la carte « Assistant IA » si la liste des fournisseurs n'a pas pu être lue. */
  readonly aiProvidersError = signal<string | null>(null);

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
    aiProvider: this.formBuilder.control<AiProvider | null>(null, Validators.required),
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
    const exampleFor = (key: NumericSettingKey): string | null => {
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
      aiProvider: this.aiProviderExampleFor(value.aiProvider),
    };
  });

  /**
   * Avertissement si le fournisseur choisi par le responsable n'a plus de clé API (null sinon).
   * Les noms viennent de la liste des fournisseurs ; l'identifiant brut sert tant qu'elle n'est pas chargée.
   */
  readonly unavailableChoiceWarning = computed(() => {
    const saved = this.settings();
    if (!saved?.unavailableAiChoice) {
      return null;
    }
    const labelOf = (id: AiProvider) =>
      this.aiProviders()?.find((provider) => provider.id === id)?.label ?? id;
    return unavailableAiChoiceWarning(
      labelOf(saved.unavailableAiChoice),
      labelOf(saved.aiProvider),
    );
  });

  constructor() {
    this.loadSettings();
    this.loadAiProviders();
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

  /**
   * Charge la liste des fournisseurs d'IA. Le champ est désactivé tant qu'elle manque : sans elle, on ne
   * saurait pas quels fournisseurs ont une clé. Désactivé, il est ignoré par la validation du formulaire
   * mais garde sa valeur (getRawValue), qui est donc renvoyée inchangée à l'enregistrement.
   */
  loadAiProviders(): void {
    const field = this.form.controls.aiProvider;
    field.disable();
    this.aiProvidersError.set(null);
    this.assistantService.getStatus().subscribe({
      next: (status) => {
        this.aiProviders.set(status.providers);
        field.enable();
      },
      error: (error: unknown) => {
        this.aiProvidersError.set(
          `La liste des fournisseurs d'IA n'a pas pu être chargée (${getErrorMessage(error)}). ` +
            'Le fournisseur actuel reste en vigueur ; les autres paramètres peuvent être enregistrés.',
        );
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

  /** Exemple du fournisseur choisi, ou null si aucun n'est choisi ou si la liste n'est pas connue. */
  private aiProviderExampleFor(id: AiProvider | null): string | null {
    const provider = this.aiProviders()?.find((candidate) => candidate.id === id);
    return provider ? aiProviderExample(provider) : null;
  }

  private buildRequest(): SettingsRequest {
    const {
      approvalThreshold,
      orderMarginDays,
      coverageDays,
      unusualConsumptionRatio,
      aiProvider,
    } = this.form.getRawValue();
    // Les « ! » sont sûrs : save() n'envoie qu'un formulaire valide, donc sans champ vide. Le fournisseur,
    // seul champ qui peut être désactivé (liste indisponible), garde alors la valeur chargée du serveur.
    return {
      approvalThreshold: approvalThreshold!,
      orderMarginDays: orderMarginDays!,
      coverageDays: coverageDays!,
      unusualConsumptionRatio: unusualConsumptionRatio!,
      aiProvider: aiProvider!,
    };
  }
}
