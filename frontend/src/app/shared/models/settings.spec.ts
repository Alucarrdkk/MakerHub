import {
  aiProviderExample,
  sameSettings,
  settingErrorMessage,
  settingExample,
  Settings,
  toSettingsRequest,
} from './settings';

const SAVED: Settings = {
  approvalThreshold: 500,
  orderMarginDays: 7,
  coverageDays: 14,
  unusualConsumptionRatio: 1.5,
  aiProvider: 'google-genai',
  unavailableAiChoice: null,
  updatedAt: null,
  updatedByName: null,
};

/** Extraction des valeurs réglables et détection d'une modification réelle. */
describe('Modèle des paramètres', () => {
  it('ne garde que les valeurs réglables, fournisseur d’IA compris', () => {
    expect(toSettingsRequest(SAVED)).toEqual({
      approvalThreshold: 500,
      orderMarginDays: 7,
      coverageDays: 14,
      unusualConsumptionRatio: 1.5,
      aiProvider: 'google-genai',
    });
  });

  it('reconnaît des valeurs identiques, et toute différence (y compris un champ vidé)', () => {
    const saved = toSettingsRequest(SAVED);
    expect(sameSettings(saved, { ...saved })).toBe(true);
    expect(sameSettings(saved, { ...saved, coverageDays: 15 })).toBe(false);
    expect(sameSettings(saved, { ...saved, approvalThreshold: null })).toBe(false);
    expect(sameSettings(saved, { ...saved, aiProvider: 'anthropic' })).toBe(false);
    expect(sameSettings(saved, { ...saved, aiProvider: null })).toBe(false);
  });
});

/** Messages d'erreur : une phrase claire par paramètre et par cas, la plus utile d'abord. */
describe('Messages d’erreur des paramètres', () => {
  it('ne renvoie rien pour un champ valide', () => {
    expect(settingErrorMessage('coverageDays', null)).toBeNull();
  });

  it('explique chaque cas avec la limite à respecter', () => {
    expect(settingErrorMessage('approvalThreshold', { min: {} })).toBe(
      'Le seuil ne peut pas être négatif. Indiquez 0 pour faire approuver tous les bons.',
    );
    expect(settingErrorMessage('approvalThreshold', { max: {} })).toBe(
      'Le seuil ne peut pas dépasser 1 000 000 €.',
    );
    expect(settingErrorMessage('orderMarginDays', { max: {} })).toBe(
      'La marge ne peut pas dépasser 60 jours.',
    );
    expect(settingErrorMessage('coverageDays', { min: {} })).toBe(
      "La couverture doit être d'au moins 1 jour.",
    );
    expect(settingErrorMessage('unusualConsumptionRatio', { min: {} })).toContain(
      "Le coefficient doit être d'au moins 1,10",
    );
    expect(settingErrorMessage('unusualConsumptionRatio', { max: {} })).toContain(
      'ne peut pas dépasser 5,00',
    );
  });

  it('donne la priorité au champ vide, puis au format, puis aux bornes', () => {
    expect(settingErrorMessage('coverageDays', { required: true, min: {} })).toContain(
      'Indiquez combien de jours',
    );
    expect(settingErrorMessage('orderMarginDays', { integer: true, max: {} })).toBe(
      'La marge se compte en jours entiers, sans virgule.',
    );
  });

  it('demande de choisir un fournisseur d’IA si aucun n’est choisi', () => {
    expect(settingErrorMessage('aiProvider', { required: true })).toBe(
      "Choisissez le fournisseur d'IA qui rédigera les réponses et les rapports.",
    );
  });
});

/** Exemples chiffrés : ils suivent la valeur saisie. */
describe('Exemples des paramètres', () => {
  it('traduit chaque valeur en conséquence concrète', () => {
    expect(settingExample('approvalThreshold', 500)).toContain('un bon de 500 € ou moins');
    expect(settingExample('approvalThreshold', 0)).toBe(
      'Avec 0 € : tout bon de commande doit être approuvé par un responsable.',
    );
    expect(settingExample('orderMarginDays', 7)).toContain('ne lui reste que 12 jours de stock');
    expect(settingExample('orderMarginDays', 0)).toContain('ne lui reste que 5 jours de stock');
    expect(settingExample('coverageDays', 14)).toContain('correspond à 19 jours de consommation');
    expect(settingExample('unusualConsumptionRatio', 1.5)).toContain('dépasse 6 par jour');
    expect(settingExample('unusualConsumptionRatio', 1.25)).toContain('dépasse 5 par jour');
    expect(settingExample('unusualConsumptionRatio', 1.8)).toContain('dépasse 7,2 par jour');
  });

  it('nomme le fournisseur d’IA choisi et son modèle', () => {
    expect(
      aiProviderExample({
        id: 'google-genai',
        label: 'Gemini',
        model: 'gemini-3.5-flash-lite',
        configured: true,
      }),
    ).toBe('Les réponses et les rapports seront rédigés par Gemini (gemini-3.5-flash-lite).');
  });
});
