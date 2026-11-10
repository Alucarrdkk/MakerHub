import { AbstractControl, ValidationErrors } from '@angular/forms';

/**
 * Équivalent front de l'annotation @NotBlank du backend : refuse une valeur vide
 * ou composée uniquement d'espaces (Validators.required, lui, accepte "   ").
 * Il remplace donc Validators.required sur les champs texte obligatoires.
 */
export function notBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  const isBlank = typeof value !== 'string' || value.trim().length === 0;
  return isBlank ? { blank: true } : null;
}
