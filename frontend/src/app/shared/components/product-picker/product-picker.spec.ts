import { FormControl } from '@angular/forms';

import { Product } from '../../models/product';
import { filterProducts, productSelected, ProductPickerValue } from './product-picker';

const screw = { id: 1, sku: 'VIS-M3', name: 'Vis M3 inox' } as Product;
const cable = { id: 2, sku: 'CAB-USB', name: 'Câble USB-C' } as Product;

/** Recherche locale et validation du sélecteur de produit. */
describe('ProductPicker', () => {
  it('filtre sur la référence ou le nom, sans tenir compte de la casse', () => {
    expect(filterProducts([screw, cable], '  ')).toEqual([screw, cable]);
    expect(filterProducts([screw, cable], 'cab')).toEqual([cable]);
    expect(filterProducts([screw, cable], 'INOX')).toEqual([screw]);
  });

  it("exige un produit choisi dans la liste, pas seulement du texte", () => {
    expect(productSelected(new FormControl<ProductPickerValue>(screw))).toBeNull();
    expect(productSelected(new FormControl<ProductPickerValue>('vis'))).toEqual({ productRequired: true });
    expect(productSelected(new FormControl<ProductPickerValue>(null))).toEqual({ productRequired: true });
  });
});
