import { callCountLabel, costLabel } from './ai-usage';

describe('Coût de l’IA', () => {
  it('affiche deux à quatre décimales', () => {
    expect(costLabel(0)).toBe('0,00 $');
    expect(costLabel(0.001859)).toBe('0,0019 $');
    expect(costLabel(12.5)).toBe('12,50 $');
  });

  it('accorde le nombre d’appels et signale les coûts inconnus', () => {
    expect(callCountLabel(0, 0)).toBe('0 appel');
    expect(callCountLabel(1, 0)).toBe('1 appel');
    expect(callCountLabel(5, 2)).toBe('5 appels, dont 2 au coût inconnu');
  });
});
