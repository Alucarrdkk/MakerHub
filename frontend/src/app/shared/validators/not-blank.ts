import { AbstractControl, ValidationErrors } from '@angular/forms';

/**
 * Équivalent front de l'annotation @NotBlank du backend : refuse une valeur vide
 * ou composée uniquement d'espaces (Validators.required, lui, accepte "   ").
 * Il s'ajoute à Validators.required sur les champs texte obligatoires : Validators.required reste utile
 * car c'est lui qu'Angular Material reconnaît pour afficher l'astérisque « obligatoire » du libellé.
 */
export function notBlank(control: AbstractControl): ValidationErrors | null {
  const value = control.value;
  const isBlank = typeof value !== 'string' || value.trim().length === 0;
  return isBlank ? { blank: true } : null;
}
