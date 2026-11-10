import { FormControl } from '@angular/forms';

import { integer, maxDecimals } from './number-validators';

/** Les validateurs doivent refuser exactement ce que le backend refuserait. */
describe('number validators', () => {
  it('integer accepte un entier ou une valeur vide, refuse une décimale', () => {
    expect(integer(new FormControl(12))).toBeNull();
    expect(integer(new FormControl(null))).toBeNull();
    expect(integer(new FormControl(2.5))).toEqual({ integer: true });
  });

  it('maxDecimals(2) accepte 2 décimales, refuse la troisième', () => {
    const validator = maxDecimals(2);
    expect(validator(new FormControl(12.5))).toBeNull();
    expect(validator(new FormControl(0.29))).toBeNull();
    expect(validator(new FormControl(null))).toBeNull();
    expect(validator(new FormControl(1.005))).toEqual({ maxDecimals: { decimals: 2 } });
    // Écart infime : le backend le refuserait, le front doit donc le refuser aussi.
    expect(validator(new FormControl(1.0000000001))).toEqual({ maxDecimals: { decimals: 2 } });
  });
});
