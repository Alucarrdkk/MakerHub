import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeFr from '@angular/common/locales/fr';
import { Component, LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { Mock } from 'vitest';

import { AssistantStatus } from '../../shared/models/assistant';
import { Settings } from '../../shared/models/settings';
import { ToastService } from '../../shared/services/toast.service';
import { AiUsageCard } from './ai-usage-card/ai-usage-card';
import { CompanyCard } from './company-card/company-card';
import { SettingsPage } from './settings';

const URL = '/api/settings';
const STATUS_URL = '/api/assistant/status';

registerLocaleData(localeFr);

/** Valeurs d'origine (jamais modifiées), modifiables par test. */
function settings(overrides: Partial<Settings> = {}): Settings {
  return {
    approvalThreshold: 500,
    orderMarginDays: 7,
    coverageDays: 14,
    unusualConsumptionRatio: 1.5,
    aiProvider: 'google-genai',
    unavailableAiChoice: null,
    updatedAt: null,
    updatedByName: null,
    ...overrides,
  };
}

/** Fournisseurs d'IA connus du serveur : Gemini toujours configuré, Claude selon le test. */
function status(claudeConfigured = true): AssistantStatus {
  return {
    configured: true,
    provider: 'google-genai',
    model: 'gemini-3.5-flash-lite',
    providers: [
      { id: 'anthropic', label: 'Claude', model: 'claude-opus-5-5', configured: claudeConfigured },
      { id: 'google-genai', label: 'Gemini', model: 'gemini-3.5-flash-lite', configured: true },
    ],
  };
}

/**
 * Remplace la carte « Entreprise », testée à part (company-card.spec.ts) : la page reste ainsi testée
 * sur ses seules requêtes (/api/settings et /api/assistant/status).
 */
@Component({ selector: 'app-company-card', template: '<p>Carte Entreprise</p>' })
class CompanyCardStub {}

/** Remplace de même la carte « Coût de l'IA », testée dans ai-usage-card.spec.ts. */
@Component({ selector: 'app-ai-usage-card', template: '' })
class AiUsageCardStub {}

/** Page « Paramètres » : chargement, bornes des champs, état du bouton et enregistrement. */
describe('SettingsPage', () => {
  let fixture: ComponentFixture<SettingsPage>;
  let page: SettingsPage;
  let http: HttpTestingController;
  let toastSuccess: Mock;

  /** Texte affiché, espaces regroupés comme le fait le navigateur. */
  function text(): string {
    return ((fixture.nativeElement as HTMLElement).textContent ?? '').replace(/\s+/g, ' ');
  }

  function saveButton(): HTMLButtonElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'button[type="submit"]',
    )!;
  }

  /** Bouton radio du fournisseur d'IA portant ce libellé (« Claude », « Gemini »). */
  function providerRadio(label: string): HTMLInputElement {
    const options = (fixture.nativeElement as HTMLElement).querySelectorAll('mat-radio-button');
    const option = Array.from(options).find((radio) => radio.textContent?.includes(label));
    return option!.querySelector<HTMLInputElement>('input[type="radio"]')!;
  }

  /**
   * Crée la page et répond à la liste des fournisseurs d'IA (chargée en même temps que les paramètres),
   * sans répondre encore au chargement des paramètres.
   */
  function createPage(aiStatus: AssistantStatus = status()): void {
    fixture = TestBed.createComponent(SettingsPage);
    page = fixture.componentInstance;
    fixture.detectChanges();
    http.expectOne(STATUS_URL).flush(aiStatus);
  }

  /** Crée la page et répond au chargement des paramètres. */
  function openWith(loaded: Settings, aiStatus: AssistantStatus = status()): void {
    createPage(aiStatus);
    http.expectOne(URL).flush(loaded);
    fixture.detectChanges();
  }

  beforeEach(() => {
    toastSuccess = vi.fn();
    TestBed.configureTestingModule({
      imports: [SettingsPage],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'fr' },
        { provide: ToastService, useValue: { success: toastSuccess, error: vi.fn() } },
      ],
    });
    TestBed.overrideComponent(SettingsPage, {
      remove: { imports: [CompanyCard, AiUsageCard] },
      add: { imports: [CompanyCardStub, AiUsageCardStub] },
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('place la carte « Entreprise » en tête, avant les paramètres de gestion', () => {
    openWith(settings());
    const root = fixture.nativeElement as HTMLElement;
    const companyCard = root.querySelector('app-company-card')!;
    const spendingCard = root.querySelector('#spending-title')!;

    expect(companyCard.textContent).toContain('Carte Entreprise');
    expect(
      companyCard.compareDocumentPosition(spendingCard) & Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it('affiche le chargement, puis les valeurs reçues dans le formulaire', () => {
    createPage();
    expect(text()).toContain('Chargement des paramètres');

    http.expectOne(URL).flush(settings());
    fixture.detectChanges();

    expect(page.form.getRawValue()).toEqual({
      approvalThreshold: 500,
      orderMarginDays: 7,
      coverageDays: 14,
      unusualConsumptionRatio: 1.5,
      aiProvider: 'google-genai',
    });
    expect(text()).toContain("Valeurs d'origine, jamais modifiées");
  });

  it('affiche l’auteur et la date de la dernière modification', () => {
    openWith(settings({ updatedAt: '2026-12-01T09:30:00', updatedByName: 'Rita Responsable' }));
    expect(text()).toContain('Dernière modification par Rita Responsable le 01/12/2026 à 09:30');
  });

  it('affiche l’erreur de chargement avec un bouton « Réessayer »', () => {
    createPage();
    http
      .expectOne(URL)
      .flush(
        { status: 500, message: 'Erreur interne.', fieldErrors: null },
        { status: 500, statusText: 'Server Error' },
      );
    fixture.detectChanges();

    expect(text()).toContain('Erreur interne.');
    expect(text()).toContain('Réessayer');
  });

  it('désactive « Enregistrer » tant que rien n’a changé', () => {
    openWith(settings());
    expect(saveButton().disabled).toBe(true);

    page.form.controls.coverageDays.setValue(21);
    fixture.detectChanges();
    expect(saveButton().disabled).toBe(false);

    // Revenir à la valeur d'origine compte comme « inchangé ».
    page.form.controls.coverageDays.setValue(14);
    fixture.detectChanges();
    expect(saveButton().disabled).toBe(true);
  });

  it('applique les bornes du serveur à chaque champ', () => {
    openWith(settings());
    const { approvalThreshold, orderMarginDays, coverageDays, unusualConsumptionRatio } =
      page.form.controls;

    const cases: [typeof approvalThreshold, number | null, boolean][] = [
      [approvalThreshold, 0, true],
      [approvalThreshold, 1_000_000, true],
      [approvalThreshold, 1_000_000.01, false],
      [approvalThreshold, -1, false],
      [approvalThreshold, 499.99, true],
      [approvalThreshold, 499.999, false],
      [approvalThreshold, null, false],
      [orderMarginDays, 0, true],
      [orderMarginDays, 60, true],
      [orderMarginDays, 61, false],
      [orderMarginDays, 2.5, false],
      [coverageDays, 0, false],
      [coverageDays, 1, true],
      [coverageDays, 180, true],
      [coverageDays, 181, false],
      [coverageDays, 7.5, false],
      [unusualConsumptionRatio, 1.09, false],
      [unusualConsumptionRatio, 1.1, true],
      [unusualConsumptionRatio, 5, true],
      [unusualConsumptionRatio, 5.01, false],
      [unusualConsumptionRatio, 1.255, false],
    ];
    for (const [control, value, valid] of cases) {
      control.setValue(value);
      expect(control.valid, `valeur ${value}`).toBe(valid);
    }
  });

  it('affiche un message clair sous un champ invalide et l’exemple suit la valeur saisie', () => {
    openWith(settings());
    expect(text()).toContain('ne lui reste que 12 jours de stock');

    const coverage = page.form.controls.coverageDays;
    coverage.setValue(181);
    coverage.markAsTouched();
    fixture.detectChanges();
    expect(text()).toContain('La couverture ne peut pas dépasser 180 jours (environ six mois).');
    expect(text()).not.toContain('correspond à');

    page.form.controls.orderMarginDays.setValue(10);
    fixture.detectChanges();
    expect(text()).toContain('ne lui reste que 15 jours de stock');
  });

  it('désactive « Enregistrer » si le formulaire est invalide, même modifié', () => {
    openWith(settings());
    page.form.controls.orderMarginDays.setValue(61);
    fixture.detectChanges();
    expect(saveButton().disabled).toBe(true);
  });

  it('envoie les valeurs, affiche le toast et la nouvelle dernière modification', () => {
    openWith(settings());
    page.form.controls.unusualConsumptionRatio.setValue(1.75);
    page.form.controls.approvalThreshold.setValue(750.5);
    fixture.detectChanges();
    saveButton().click();
    fixture.detectChanges();

    const request = http.expectOne(URL);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      approvalThreshold: 750.5,
      orderMarginDays: 7,
      coverageDays: 14,
      unusualConsumptionRatio: 1.75,
      aiProvider: 'google-genai',
    });
    expect(saveButton().disabled).toBe(true);
    expect(saveButton().textContent).toContain('Enregistrement…');

    request.flush(
      settings({
        approvalThreshold: 750.5,
        unusualConsumptionRatio: 1.75,
        updatedAt: '2026-12-07T14:05:00',
        updatedByName: 'Rita Responsable',
      }),
    );
    fixture.detectChanges();

    expect(toastSuccess).toHaveBeenCalledWith('Paramètres enregistrés.');
    expect(text()).toContain('Dernière modification par Rita Responsable le 07/12/2026 à 14:05');
    // Les valeurs enregistrées deviennent la nouvelle référence : plus rien à enregistrer.
    expect(saveButton().disabled).toBe(true);
  });

  it('affiche le message du serveur si l’enregistrement est refusé', () => {
    openWith(settings());
    page.form.controls.coverageDays.setValue(30);
    page.save();
    http.expectOne(URL).flush(
      {
        status: 400,
        message: 'Données invalides.',
        fieldErrors: { coverageDays: 'La couverture doit être comprise entre 1 et 180 jours' },
      },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect(text()).toContain('Données invalides.');
    expect(text()).toContain('La couverture doit être comprise entre 1 et 180 jours');
    expect(toastSuccess).not.toHaveBeenCalled();
    // La saisie est conservée pour être corrigée.
    expect(page.form.controls.coverageDays.value).toBe(30);
  });

  it('« Annuler les modifications » remet les valeurs chargées', () => {
    openWith(settings());
    page.form.controls.approvalThreshold.setValue(1200);
    page.discardChanges();
    fixture.detectChanges();

    expect(page.form.controls.approvalThreshold.value).toBe(500);
    expect(saveButton().disabled).toBe(true);
  });

  describe('fournisseur d’IA', () => {
    it('propose les fournisseurs du serveur et coche celui en vigueur', () => {
      openWith(settings());

      expect(providerRadio('Gemini').checked).toBe(true);
      expect(providerRadio('Claude').checked).toBe(false);
      expect(text()).toContain('claude-opus-5-5');
      expect(text()).toContain(
        'Les réponses et les rapports seront rédigés par Gemini (gemini-3.5-flash-lite).',
      );
    });

    it('désactive un fournisseur sans clé API, avec la raison', () => {
      openWith(settings(), status(false));

      expect(providerRadio('Claude').disabled).toBe(true);
      expect(providerRadio('Gemini').disabled).toBe(false);
      expect(text()).toContain(
        "claude-opus-5-5 · non disponible : l'administrateur de l'installation doit d'abord ajouter " +
          'la clé API de ce fournisseur.',
      );
    });

    it('avertit quand le fournisseur choisi a perdu sa clé API', () => {
      openWith(settings({ unavailableAiChoice: 'anthropic' }), status(false));

      expect(text()).toContain(
        "Claude avait été choisi, mais sa clé API n'est plus installée sur le serveur : en attendant, " +
          'les réponses et les rapports sont rédigés par Gemini.',
      );
      expect(text()).toContain(
        'Si vous enregistrez cette page, Gemini deviendra le fournisseur choisi.',
      );
    });

    it('n’affiche aucun avertissement quand le choix est utilisable', () => {
      openWith(settings(), status(false));

      expect(text()).not.toContain('avait été choisi');
    });

    it('l’exemple suit le choix et le fournisseur choisi est envoyé dans le PUT', () => {
      openWith(settings());
      providerRadio('Claude').click();
      fixture.detectChanges();

      expect(text()).toContain(
        'Les réponses et les rapports seront rédigés par Claude (claude-opus-5-5).',
      );
      expect(saveButton().disabled).toBe(false);
      saveButton().click();

      const request = http.expectOne(URL);
      expect(request.request.method).toBe('PUT');
      expect(request.request.body.aiProvider).toBe('anthropic');
      request.flush(settings({ aiProvider: 'anthropic' }));
    });

    it('demande de choisir un fournisseur si aucun n’est choisi', () => {
      openWith(settings());
      page.form.controls.aiProvider.setValue(null);
      fixture.detectChanges();

      expect(text()).toContain(
        "Choisissez le fournisseur d'IA qui rédigera les réponses et les rapports.",
      );
      expect(saveButton().disabled).toBe(true);
    });

    it('garde la page utilisable si la liste des fournisseurs ne peut pas être lue', () => {
      fixture = TestBed.createComponent(SettingsPage);
      page = fixture.componentInstance;
      fixture.detectChanges();
      http
        .expectOne(STATUS_URL)
        .flush(
          { status: 500, message: 'Erreur interne.', fieldErrors: null },
          { status: 500, statusText: 'Server Error' },
        );
      http.expectOne(URL).flush(settings());
      fixture.detectChanges();

      expect(text()).toContain("La liste des fournisseurs d'IA n'a pas pu être chargée");
      expect(page.form.controls.aiProvider.disabled).toBe(true);
      expect((fixture.nativeElement as HTMLElement).querySelector('mat-radio-group')).toBeNull();

      // Les autres réglages s'enregistrent ; le fournisseur en vigueur est renvoyé inchangé.
      page.form.controls.coverageDays.setValue(21);
      fixture.detectChanges();
      saveButton().click();
      const request = http.expectOne(URL);
      expect(request.request.body).toMatchObject({ coverageDays: 21, aiProvider: 'google-genai' });
      request.flush(settings({ coverageDays: 21 }));
    });
  });
});
