import { sameSettings, Settings, toSettingsRequest } from './settings';

const SAVED: Settings = {
  approvalThreshold: 500,
  orderMarginDays: 7,
  coverageDays: 14,
  unusualConsumptionRatio: 1.5,
  updatedAt: null,
  updatedByName: null,
};

/** Extraction des valeurs réglables et détection d'une modification réelle. */
describe('Modèle des paramètres', () => {
  it('ne garde que les quatre valeurs réglables', () => {
    expect(toSettingsRequest(SAVED)).toEqual({
      approvalThreshold: 500,
      orderMarginDays: 7,
      coverageDays: 14,
      unusualConsumptionRatio: 1.5,
    });
  });

  it('reconnaît des valeurs identiques, et toute différence (y compris un champ vidé)', () => {
    const saved = toSettingsRequest(SAVED);
    expect(sameSettings(saved, { ...saved })).toBe(true);
    expect(sameSettings(saved, { ...saved, coverageDays: 15 })).toBe(false);
    expect(sameSettings(saved, { ...saved, approvalThreshold: null })).toBe(false);
  });
});
