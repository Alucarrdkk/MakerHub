import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MatDialog, MatDialogRef } from '@angular/material/dialog';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';
import type { MockInstance } from 'vitest';

import { lastCompletedWeekStart, WeeklyReportSummary } from '../../shared/models/weekly-report';
import { WeeklyReports } from './weekly-reports';

const LIST_URL = '/api/weekly-reports';
const GENERATE_URL = '/api/weekly-reports/generate';

function page(content: Partial<WeeklyReportSummary>[]) {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages: 1 };
}

/**
 * Confirmation avant de remplacer le rapport de la semaine dernière : décidée d'après le rapport le plus
 * récent relu sur le serveur, quelle que soit la page affichée.
 */
describe('WeeklyReports', () => {
  let fixture: ComponentFixture<WeeklyReports>;
  let http: HttpTestingController;
  let openDialog: MockInstance<MatDialog['open']>;

  /** Clic sur « Générer », puis réponse à la relecture du rapport le plus récent. */
  function generateWithLatest(latest: Partial<WeeklyReportSummary> | null): void {
    fixture.componentInstance.generate();
    const check = http.expectOne(
      (req) =>
        req.url === LIST_URL && req.params.get('page') === '0' && req.params.get('size') === '1',
    );
    check.flush(page(latest ? [latest] : []));
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [WeeklyReports],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(), // Route vide : la navigation vers le détail après la génération doit pouvoir aboutir.
        provideRouter([{ path: '**', children: [] }]),
      ],
    });
    http = TestBed.inject(HttpTestingController);
    // Le dialogue est simulé : l'utilisateur renonce, rien ne doit alors être généré.
    openDialog = vi
      .spyOn(TestBed.inject(MatDialog), 'open')
      .mockReturnValue({ afterClosed: () => of(undefined) } as MatDialogRef<unknown>);

    fixture = TestBed.createComponent(WeeklyReports);
    TestBed.tick();
    http.expectOne('/api/assistant/status').flush({
      configured: true,
      provider: 'anthropic',
      model: 'claude-opus-5-5',
      providers: [
        { id: 'anthropic', label: 'Claude', model: 'claude-opus-5-5', configured: true },
        { id: 'google-genai', label: 'Gemini', model: 'gemini-3.5-flash-lite', configured: false },
      ],
    });
    // Liste affichée : une page plus ancienne, qui ne contient pas la semaine dernière.
    http
      .expectOne((req) => req.url === LIST_URL && req.params.get('size') === '20')
      .flush(page([{ id: 1, weekStart: '2020-01-06', weekNumber: 2 }]));
  });

  afterEach(() => http.verify());

  it('indique quel fournisseur d’IA rédigera le rapport', () => {
    fixture.detectChanges();
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Le rapport sera rédigé par Claude (claude-opus-5-5), choisi par le responsable.',
    );
  });

  it('demande confirmation si la semaine dernière a déjà un rapport, même absent de la page affichée', () => {
    generateWithLatest({ id: 9, weekStart: lastCompletedWeekStart(), weekNumber: 48 });

    expect(openDialog).toHaveBeenCalledTimes(1);
    http.expectNone(GENERATE_URL);
  });

  it('génère directement si la semaine dernière n’a pas encore de rapport', () => {
    generateWithLatest({ id: 1, weekStart: '2020-01-06', weekNumber: 2 });

    expect(openDialog).not.toHaveBeenCalled();
    const request = http.expectOne(GENERATE_URL);
    expect(request.request.method).toBe('POST');
    request.flush({ id: 10 });
  });
});
