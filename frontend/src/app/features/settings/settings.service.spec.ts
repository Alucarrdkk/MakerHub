import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { SettingsRequest } from '../../shared/models/settings';
import { SettingsService } from './settings.service';

/** Adresse et verbes de l'API des paramètres de gestion. */
describe('SettingsService', () => {
  let service: SettingsService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(SettingsService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lit les paramètres avec GET', () => {
    service.get().subscribe();
    const request = http.expectOne('/api/settings');
    expect(request.request.method).toBe('GET');
    request.flush({});
  });

  it('enregistre les valeurs réglables, fournisseur d’IA compris, avec PUT', () => {
    const body: SettingsRequest = {
      approvalThreshold: 750.5,
      orderMarginDays: 10,
      coverageDays: 21,
      unusualConsumptionRatio: 1.75,
      aiProvider: 'anthropic',
    };
    service.update(body).subscribe();
    const request = http.expectOne('/api/settings');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual(body);
    request.flush({});
  });
});
