/**
 * Fiche de l'entreprise cliente (nom, adresse, TVA, contact), calquée exactement sur le DTO de
 * GET / PUT /api/company. Prévistock est le nom du logiciel ; cette fiche décrit l'entreprise qui l'utilise :
 * son nom s'affiche sous le logo et ses coordonnées figurent sur les bons envoyés aux fournisseurs.
 */

/** Réponse de GET et PUT /api/company. Les champs facultatifs valent null s'ils ne sont pas renseignés. */
export interface Company {
  name: string;
  addressLine: string | null;
  postalCode: string | null;
  city: string | null;
  country: string | null;
  vatNumber: string | null;
  email: string | null;
  phone: string | null;
  /** Vrai tant que le nom vaut encore la valeur d'installation « Mon entreprise » : fiche à compléter. */
  needsSetup: boolean;
  /** Date ISO de la dernière modification ; null si la fiche n'a jamais été modifiée. */
  updatedAt: string | null;
  /** Nom complet de l'auteur de la dernière modification ; null si jamais modifiée. */
  updatedByName: string | null;
}

/** Corps de PUT /api/company : les champs modifiables, sans les informations calculées ni la traçabilité. */
export type CompanyRequest = Pick<
  Company,
  'name' | 'addressLine' | 'postalCode' | 'city' | 'country' | 'vatNumber' | 'email' | 'phone'
>;

/** Nom d'un champ de la fiche (nom du champ du formulaire). */
export type CompanyField = keyof CompanyRequest;

/** Valeurs du formulaire : toujours du texte, une chaîne vide pour un champ non renseigné. */
export type CompanyFormValue = Record<CompanyField, string>;

/** Longueurs maximales : mêmes valeurs que la validation du backend (qui revalide de toute façon). */
export const COMPANY_LIMITS: Record<CompanyField, number> = {
  name: 120,
  addressLine: 200,
  postalCode: 20,
  city: 100,
  country: 100,
  vatNumber: 30,
  email: 254,
  phone: 30,
};

/** Libellés des champs, réutilisés dans les messages d'erreur. */
export const COMPANY_LABELS: Record<CompanyField, string> = {
  name: "Nom de l'entreprise",
  addressLine: 'Adresse',
  postalCode: 'Code postal',
  city: 'Ville',
  country: 'Pays',
  vatNumber: 'Numéro de TVA',
  email: 'E-mail',
  phone: 'Téléphone',
};

/** Ordre de priorité : on n'affiche qu'un message, celui qui aide le plus à corriger la saisie. */
const ERROR_PRIORITY = ['required', 'blank', 'email', 'maxlength'] as const;

/**
 * Message d'erreur à afficher sous un champ, ou null si le champ est valide.
 * `errors` est la propriété `errors` du contrôle Angular (clés des validateurs en échec).
 */
export function companyErrorMessage(
  field: CompanyField,
  errors: Record<string, unknown> | null,
): string | null {
  if (!errors) {
    return null;
  }
  const error = ERROR_PRIORITY.find((candidate) => candidate in errors);
  switch (error) {
    case 'required':
    case 'blank':
      return "Indiquez le nom de l'entreprise : il apparaît sur les bons de commande.";
    case 'email':
      return 'Indiquez une adresse e-mail valide, par exemple achats@entreprise.be.';
    case 'maxlength':
      return `${COMPANY_LABELS[field]} : ${COMPANY_LIMITS[field]} caractères au maximum.`;
    default:
      return null;
  }
}

/** Recopie une fiche dans le formulaire : un champ null devient une chaîne vide. */
export function toCompanyFormValue(company: Company): CompanyFormValue {
  return {
    name: company.name,
    addressLine: company.addressLine ?? '',
    postalCode: company.postalCode ?? '',
    city: company.city ?? '',
    country: company.country ?? '',
    vatNumber: company.vatNumber ?? '',
    email: company.email ?? '',
    phone: company.phone ?? '',
  };
}

/**
 * Corps du PUT à partir du formulaire : espaces autour retirés, et champ facultatif vide envoyé à null
 * (et non ""), comme le backend le stocke et le renvoie.
 */
export function toCompanyRequest(value: CompanyFormValue): CompanyRequest {
  const optional = (text: string): string | null => text.trim() || null;
  return {
    name: value.name.trim(),
    addressLine: optional(value.addressLine),
    postalCode: optional(value.postalCode),
    city: optional(value.city),
    country: optional(value.country),
    vatNumber: optional(value.vatNumber),
    email: optional(value.email),
    phone: optional(value.phone),
  };
}

/**
 * Vrai si la saisie correspond à la fiche enregistrée : le bouton « Enregistrer » reste alors désactivé.
 * La comparaison porte sur les valeurs nettoyées : ajouter seulement des espaces n'est pas une modification.
 */
export function sameCompany(saved: Company, edited: CompanyFormValue): boolean {
  const request = toCompanyRequest(edited);
  return (Object.keys(request) as CompanyField[]).every((field) => saved[field] === request[field]);
}
