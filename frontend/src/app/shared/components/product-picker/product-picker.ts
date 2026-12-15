import { ChangeDetectionStrategy, Component, computed, effect, input, signal } from '@angular/core';
import {
  AbstractControl,
  FormControl,
  ReactiveFormsModule,
  ValidationErrors,
} from '@angular/forms';
import { MatAutocompleteModule } from '@angular/material/autocomplete';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule, SubscriptSizing } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';

import { Product } from '../../models/product';

/**
 * Valeur du champ : le produit choisi dans la liste, ou le texte en cours de frappe
 * (mat-autocomplete écrit dans le même contrôle le texte saisi puis l'option choisie).
 */
export type ProductPickerValue = Product | string | null;

/** Produit réellement choisi, ou null si l'utilisateur n'a fait que taper du texte. */
export function asProduct(value: ProductPickerValue): Product | null {
  return typeof value === 'object' ? value : null;
}

/** Validateur « produit obligatoire » : un texte tapé sans choisir d'option ne suffit pas. */
export function productSelected(
  control: AbstractControl<ProductPickerValue>,
): ValidationErrors | null {
  return asProduct(control.value) ? null : { productRequired: true };
}

/** Filtre sur la référence ou le nom, sans tenir compte de la casse (même règle que la recherche des produits). */
export function filterProducts(products: Product[], search: string): Product[] {
  const term = search.trim().toLowerCase();
  if (!term) {
    return products;
  }
  return products.filter(
    (product) =>
      product.sku.toLowerCase().includes(term) || product.name.toLowerCase().includes(term),
  );
}

/**
 * Champ de choix d'un produit avec recherche par référence ou nom (mat-autocomplete).
 * Utilisé par le filtre de l'historique et par le dialogue de saisie d'un mouvement.
 * Le contrôle appartient au parent, qui y ajoute ses validateurs (ex. productSelected) :
 * ce composant ne fait qu'afficher le champ et la liste filtrée.
 * Le filtrage est fait ici, sur la liste déjà chargée : une simple recherche locale suffit pour quelques
 * dizaines de produits et évite un appel au serveur à chaque frappe.
 */
@Component({
  selector: 'app-product-picker',
  imports: [
    ReactiveFormsModule,
    MatAutocompleteModule,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
  ],
  template: `
    <mat-form-field [subscriptSizing]="subscriptSizing()">
      <mat-label>{{ label() }}</mat-label>
      <input
        matInput
        type="text"
        [formControl]="control()"
        [matAutocomplete]="auto"
        placeholder="Référence ou nom"
        autocomplete="off"
      />
      @if (value()) {
        <button
          matSuffix
          mat-icon-button
          type="button"
          aria-label="Effacer le produit"
          (click)="clear()"
        >
          <mat-icon>close</mat-icon>
        </button>
      }
      <!-- requireSelection : un texte qui ne correspond à aucune option est effacé en quittant le champ.
           autoActiveFirstOption : Entrée choisit directement le premier résultat (saisie rapide). -->
      <mat-autocomplete
        #auto="matAutocomplete"
        [displayWith]="displayProduct"
        requireSelection
        autoActiveFirstOption
      >
        @for (product of filteredProducts(); track product.id) {
          <mat-option [value]="product">
            <span class="sku">{{ product.sku }}</span>
            {{ product.name }}
          </mat-option>
        } @empty {
          <mat-option disabled>Aucun produit ne correspond.</mat-option>
        }
      </mat-autocomplete>
      <mat-error>Choisissez un produit dans la liste.</mat-error>
    </mat-form-field>
  `,
  styles: `
    :host {
      display: block;
    }

    mat-form-field {
      width: 100%;
    }

    /* .sku vient de styles.scss ; ici, seulement son écart avec le nom dans la liste. */
    .sku {
      margin-right: var(--app-space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProductPicker {
  readonly control = input.required<FormControl<ProductPickerValue>>();
  readonly products = input.required<Product[]>();
  readonly label = input('Produit');
  /** 'dynamic' dans une barre de filtres (pas de place réservée sous le champ), 'fixed' dans un formulaire. */
  readonly subscriptSizing = input<SubscriptSizing>('fixed');

  /** Copie de la valeur du contrôle sous forme de signal, pour que l'affichage suive aussi les changements faits par le parent. */
  readonly value = signal<ProductPickerValue>(null);

  /** Pendant la frappe, la valeur est le texte tapé ; une fois un produit choisi, toute la liste est proposée. */
  readonly filteredProducts = computed(() => {
    const value = this.value();
    return filterProducts(this.products(), typeof value === 'string' ? value : '');
  });

  /** Texte affiché dans le champ une fois un produit choisi. */
  readonly displayProduct = (value: ProductPickerValue): string => {
    if (typeof value === 'string') {
      return value;
    }
    return value ? `${value.sku} — ${value.name}` : '';
  };

  constructor() {
    // Se réabonne si le parent fournit un autre contrôle ; onCleanup évite un abonnement qui fuit.
    effect((onCleanup) => {
      const control = this.control();
      this.value.set(control.value);
      const subscription = control.valueChanges.subscribe((value) => this.value.set(value));
      onCleanup(() => subscription.unsubscribe());
    });
  }

  clear(): void {
    this.control().setValue(null);
  }
}
