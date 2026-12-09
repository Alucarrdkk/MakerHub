import {
  Company,
  companyErrorMessage,
  sameCompany,
  toCompanyFormValue,
  toCompanyRequest,
} from './company';

const SAVED: Company = {
  name: 'Atelier Dupont',
  addressLine: 'Rue des Forges 12',
  postalCode: '4000',
  city: 'Liège',
  country: null,
  vatNumber: null,
  email: null,
  phone: null,
  needsSetup: false,
  updatedAt: null,
  updatedByName: null,
};

/** Conversions entre la fiche, le formulaire et le corps du PUT ; messages d'erreur. */
describe('Modèle de la fiche entreprise', () => {
  it('recopie la fiche dans le formulaire, champs null en chaînes vides', () => {
    expect(toCompanyFormValue(SAVED)).toEqual({
      name: 'Atelier Dupont',
      addressLine: 'Rue des Forges 12',
      postalCode: '4000',
      city: 'Liège',
      country: '',
      vatNumber: '',
      email: '',
      phone: '',
    });
  });

  it('retire les espaces et envoie null pour un champ vide ou blanc', () => {
    const value = { ...toCompanyFormValue(SAVED), name: '  Atelier Dupont ', email: '   ' };
    expect(toCompanyRequest(value)).toEqual({
      name: 'Atelier Dupont',
      addressLine: 'Rue des Forges 12',
      postalCode: '4000',
      city: 'Liège',
      country: null,
      vatNumber: null,
      email: null,
      phone: null,
    });
  });

  it('ne compte pas des espaces ajoutés comme une modification', () => {
    const form = toCompanyFormValue(SAVED);
    expect(sameCompany(SAVED, form)).toBe(true);
    expect(sameCompany(SAVED, { ...form, city: ' Liège ', phone: '  ' })).toBe(true);
    expect(sameCompany(SAVED, { ...form, country: 'Belgique' })).toBe(false);
  });

  it('donne un message clair par erreur, le plus utile d’abord', () => {
    expect(companyErrorMessage('name', null)).toBeNull();
    expect(companyErrorMessage('name', { required: true, blank: true })).toContain(
      "Indiquez le nom de l'entreprise",
    );
    expect(companyErrorMessage('email', { email: true })).toContain('adresse e-mail valide');
    expect(companyErrorMessage('vatNumber', { maxlength: {} })).toBe(
      'Numéro de TVA : 30 caractères au maximum.',
    );
  });
});
