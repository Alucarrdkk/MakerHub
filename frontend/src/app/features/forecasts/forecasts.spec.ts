import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeFr from '@angular/common/locales/fr';
import { LOCALE_ID } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { Settings } from '../../shared/models/settings';
import { Forecasts } from './forecasts';

registerLocaleData(localeFr);

const SETTINGS: Settings = {
  approvalThreshold: 500,
  orderMarginDays: 10,
  coverageDays: 14,
  unusualConsumptionRatio: 1.8,
  aiProvider: 'google-genai',
  unavailableAiChoice: null,
  updatedAt: null,
  updatedByName: null,
};

/** L'aide des prévisions cite les paramètres courants, ou reste générique s'ils sont illisibles. */
describe('Forecasts (aide sur les formules)', () => {
  let fixture: ComponentFixture<Forecasts>;
  let http: HttpTestingController;

  /** Texte de l'aide, espaces regroupés comme le fait le navigateur. */
  function helpText(): string {
    const help = (fixture.nativeElement as HTMLElement).querySelector('.help-list');
    return (help?.textContent ?? '').replace(/\s+/g, ' ');
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [Forecasts],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: LOCALE_ID, useValue: 'fr' },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Forecasts);
    fixture.detectChanges();
    http.expectOne('/api/forecasts').flush([]);
  });

  afterEach(() => http.verify());

  it('affiche le coefficient et la marge en vigueur', () => {
    http.expectOne('/api/settings').flush(SETTINGS);
    fixture.detectChanges();

    expect(helpText()).toContain('1,8 × la consommation moyenne');
    expect(helpText()).toContain('délai de livraison du produit + 10 jours');
    expect(helpText()).not.toContain('1,5');
  });

  it('reste générique, sans chiffre, si les paramètres ne peuvent pas être lus', () => {
    http
      .expectOne('/api/settings')
      .flush({ status: 500, message: 'Erreur.' }, { status: 500, statusText: 'Server Error' });
    fixture.detectChanges();

    expect(helpText()).toContain('selon le coefficient fixé dans les paramètres');
    expect(helpText()).toContain('la marge de sécurité fixée dans les paramètres');
    // Le tableau reste affiché : l'échec des paramètres ne bloque pas la page.
    expect((fixture.nativeElement as HTMLElement).querySelector('table')).not.toBeNull();
  });
});
