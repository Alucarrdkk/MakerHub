import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AiUsageTotals } from '../../../shared/models/ai-usage';
import { AiUsageCard } from './ai-usage-card';

const URL = '/api/ai-usage/summary';

function totals(overrides: Partial<AiUsageTotals> = {}): AiUsageTotals {
  return {
    callCount: 0,
    unknownCostCallCount: 0,
    estimatedCostUsd: 0,
    assistantCostUsd: 0,
    weeklyReportCostUsd: 0,
    ...overrides,
  };
}

describe('AiUsageCard', () => {
  let fixture: ComponentFixture<AiUsageCard>;
  let http: HttpTestingController;

  /** Texte de chaque période, morceau par morceau (intitulé, coût, appels, répartition). */
  function periods(): string[][] {
    const groups = (fixture.nativeElement as HTMLElement).querySelectorAll('dl > div');
    return Array.from(groups).map((group) =>
      Array.from(group.children).map((child) => child.textContent!.trim()),
    );
  }

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent!;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(AiUsageCard);
    fixture.detectChanges();
  });

  afterEach(() => http.verify());

  it('affiche le coût, les appels et la répartition de chaque période', () => {
    expect(text()).toContain('Chargement du coût');

    http.expectOne(URL).flush({
      currentMonth: totals({
        callCount: 12,
        estimatedCostUsd: 0.024,
        assistantCostUsd: 0.006,
        weeklyReportCostUsd: 0.018,
      }),
      previousMonth: totals(),
      allTime: totals({ callCount: 40, estimatedCostUsd: 1.5 }),
    });
    fixture.detectChanges();

    expect(periods()).toEqual([
      ['Ce mois-ci', '0,024 $', '12 appels', 'Assistant 0,006 $ · Rapports 0,018 $'],
      ['Mois précédent', '0,00 $', '0 appel', 'Assistant 0,00 $ · Rapports 0,00 $'],
      ['Depuis le début', '1,50 $', '40 appels', 'Assistant 0,00 $ · Rapports 0,00 $'],
    ]);
    expect(text()).not.toContain('inconnu');
  });

  it('signale les appels dont le coût est inconnu', () => {
    http.expectOne(URL).flush({
      currentMonth: totals(),
      previousMonth: totals(),
      allTime: totals({ callCount: 2, unknownCostCallCount: 2 }),
    });
    fixture.detectChanges();

    expect(text()).toContain('2 appels, dont 2 au coût inconnu');
  });

  it('propose de réessayer si le chargement échoue', () => {
    http
      .expectOne(URL)
      .flush({ message: 'Erreur du serveur' }, { status: 500, statusText: 'Erreur' });
    fixture.detectChanges();

    (fixture.nativeElement as HTMLElement).querySelector('button')!.click();

    http
      .expectOne(URL)
      .flush({ currentMonth: totals(), previousMonth: totals(), allTime: totals() });
    fixture.detectChanges();
    expect(periods()).toHaveLength(3);
  });
});
