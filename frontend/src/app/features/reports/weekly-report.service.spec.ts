import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { WeeklyReportService } from './weekly-report.service';

/** Adresses, paramètres et verbes de l'API des rapports hebdomadaires. */
describe('WeeklyReportService', () => {
  let service: WeeklyReportService;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(WeeklyReportService);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('envoie la pagination de la liste', () => {
    service.getPage(1, 20).subscribe();
    const request = http.expectOne((req) => req.url === '/api/weekly-reports');
    expect(request.request.params.get('page')).toBe('1');
    expect(request.request.params.get('size')).toBe('20');
    request.flush({ content: [], page: 1, size: 20, totalElements: 0, totalPages: 0 });
  });

  it('lit un rapport par son identifiant', () => {
    service.getById(7).subscribe();
    http.expectOne('/api/weekly-reports/7').flush({});
  });

  it('lance la génération avec POST, sans corps', () => {
    service.generate().subscribe();
    const request = http.expectOne('/api/weekly-reports/generate');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toBeNull();
    request.flush({});
  });
});
