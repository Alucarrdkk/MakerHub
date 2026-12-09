import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { CompanyRequest } from '../shared/models/company';
import { CompanyService } from './company.service';

/** Adresse et verbes de l'API de la fiche entreprise. */
describe('CompanyService', () => {
  let service: CompanyService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(CompanyService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lit la fiche avec GET', () => {
    service.get().subscribe();
    const request = http.expectOne('/api/company');
    expect(request.request.method).toBe('GET');
    request.flush({});
  });

  it('enregistre la fiche avec PUT, champs vides à null', () => {
    const body: CompanyRequest = {
      name: 'Atelier Dupont',
      addressLine: 'Rue des Forges 12',
      postalCode: '4000',
      city: 'Liège',
      country: null,
      vatNumber: 'BE0123456789',
      email: null,
      phone: null,
    };
    service.update(body).subscribe();
    const request = http.expectOne('/api/company');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual(body);
    request.flush({});
  });
});
