import { FrenchPaginatorIntl } from './french-paginator-intl';

/** Le libellé de plage doit rester juste sur la dernière page, souvent incomplète. */
describe('FrenchPaginatorIntl', () => {
  const intl = new FrenchPaginatorIntl();

  it('affiche la plage en français', () => {
    expect(intl.getRangeLabel(0, 20, 0)).toBe('0 sur 0');
    expect(intl.getRangeLabel(1, 20, 135)).toBe('21 – 40 sur 135');
    expect(intl.getRangeLabel(6, 20, 135)).toBe('121 – 135 sur 135');
  });
});
