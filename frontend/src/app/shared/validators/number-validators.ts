import { AbstractControl, ValidationErrors, ValidatorFn } from '@angular/forms';

/**
 * Validateurs numériques alignés sur les règles du backend.
 * Une valeur vide (null) est acceptée : c'est le rôle de Validators.required de la refuser,
 * comme côté Java où @NotNull et les règles de format sont séparées.
 */

/** Refuse les nombres à virgule (ex. un délai de 2,5 jours ou un seuil de 1,5). */
export function integer(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  if (value === null || value === '') {
    return null;
  }
  return Number.isInteger(value) ? null : { integer: true };
}

/**
 * Limite le nombre de décimales (ex. 2 pour un prix, comme @Digits(fraction = 2) côté backend).
 * La valeur est arrondie à `decimals` chiffres avec toFixed (ex. 12.345 → "12.35"), puis comparée
 * à la valeur saisie : si l'arrondi l'a changée, c'est qu'il y avait trop de décimales.
 * On évite ainsi une multiplication par 100, imprécise en virgule flottante (0.29 × 100 = 28.999…).
 */
export function maxDecimals(decimals: number): ValidatorFn {
  return (control: AbstractControl): ValidationErrors | null => {
    const value = control.value;
    if (typeof value !== 'number') {
      return null;
    }
    const isRounded = Number(value.toFixed(decimals)) === value;
    return isRounded ? null : { maxDecimals: { decimals } };
  };
}
