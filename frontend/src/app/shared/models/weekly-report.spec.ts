import { generatedByLabel, lastCompletedWeekStart, WeeklyReportSummary } from './weekly-report';

/** Semaine couverte par « Générer » et auteur affiché dans la liste. */
describe('Rapports hebdomadaires', () => {
  it('vise le lundi de la semaine précédente, quel que soit le jour', () => {
    // Lundi 30/11/2026, dimanche 06/12/2026 : même semaine, rapport de la semaine du 23/11.
    expect(lastCompletedWeekStart(new Date('2026-11-30T06:00:00Z'))).toBe('2026-11-23');
    expect(lastCompletedWeekStart(new Date('2026-12-06T21:00:00Z'))).toBe('2026-11-23');
    // Changement d'année : le lundi 04/01/2027 vise la semaine du 28/12/2026.
    expect(lastCompletedWeekStart(new Date('2027-01-04T10:00:00Z'))).toBe('2026-12-28');
  });

  it('lit la date du jour dans le fuseau de l’atelier, pas dans celui du navigateur', () => {
    // Dimanche 29/11 à 23 h 30 UTC = déjà lundi 30/11 à 0 h 30 à Bruxelles : nouvelle semaine.
    const instant = new Date('2026-11-29T23:30:00Z');
    expect(lastCompletedWeekStart(instant)).toBe('2026-11-23');
    // Le même instant, vu depuis l'UTC, est encore dimanche : la semaine visée serait la précédente.
    expect(lastCompletedWeekStart(instant, 'UTC')).toBe('2026-11-16');
  });

  it('affiche « Automatique », l’auteur, ou un repli si son compte a disparu', () => {
    const report = {
      generationMode: 'MANUAL',
      generatedByName: 'Marc Magasinier',
    } as WeeklyReportSummary;
    expect(
      generatedByLabel({ ...report, generationMode: 'SCHEDULED', generatedByName: null }),
    ).toBe('Automatique');
    expect(generatedByLabel(report)).toBe('Marc Magasinier');
    expect(generatedByLabel({ ...report, generatedByName: null })).toBe('Compte supprimé');
  });
});
