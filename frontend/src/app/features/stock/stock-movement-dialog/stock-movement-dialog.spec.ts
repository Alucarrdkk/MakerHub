import { FormControl, FormGroup } from '@angular/forms';

import { Product } from '../../../shared/models/product';
import { stockAfterMovement, StockMovementType } from '../../../shared/models/stock-movement';
import { stockAvailable } from './stock-movement-dialog';

/** Produit minimal pour les tests : seuls l'identifiant et le stock comptent ici. */
const product = { id: 1, sku: 'VIS-M3', name: 'Vis M3', unit: 'pièce', currentStock: 10 } as Product;

function movementForm(type: StockMovementType, quantity: number | null, selected: Product | string | null = product) {
  return new FormGroup({
    product: new FormControl(selected),
    type: new FormControl(type),
    quantity: new FormControl(quantity),
  });
}

/** Aperçu et contrôle immédiat du dialogue : mêmes règles que le backend. */
describe('Saisie d’un mouvement de stock', () => {
  it('calcule le stock après une entrée ou une sortie', () => {
    expect(stockAfterMovement(10, 'IN', 5)).toBe(15);
    expect(stockAfterMovement(10, 'OUT', 3)).toBe(7);
  });

  it('accepte une sortie égale au stock, refuse une sortie supérieure', () => {
    expect(stockAvailable(movementForm('OUT', 10))).toBeNull();
    expect(stockAvailable(movementForm('OUT', 11))).toEqual({ insufficientStock: { available: 10 } });
  });

  it('ne contrôle pas les entrées ni un produit non choisi', () => {
    expect(stockAvailable(movementForm('IN', 500))).toBeNull();
    expect(stockAvailable(movementForm('OUT', 500, 'vis'))).toBeNull();
    expect(stockAvailable(movementForm('OUT', null))).toBeNull();
  });
});
