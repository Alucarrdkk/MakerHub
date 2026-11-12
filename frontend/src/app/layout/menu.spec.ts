import { findMenuEntry, initialsOf, menuSectionsFor } from './menu';

/** Titre de la page courante, initiales de l'utilisateur et filtrage du menu par rôle. */
describe('Menu de la coquille', () => {
  it('retrouve la page courante par le préfixe le plus long', () => {
    expect(findMenuEntry('/products')?.label).toBe('Produits');
    expect(findMenuEntry('/orders/12')?.label).toBe('Bons de commande');
  });

  it('ne fait correspondre « / » qu’à lui-même', () => {
    expect(findMenuEntry('/')?.label).toBe('Tableau de bord');
    expect(findMenuEntry('/inconnue')).toBeUndefined();
  });

  it('ignore les paramètres et l’ancre de l’adresse', () => {
    expect(findMenuEntry('/stock?page=2')?.label).toBe('Mouvements de stock');
    expect(findMenuEntry('/?onglet=1#haut')?.label).toBe('Tableau de bord');
  });

  it('calcule les initiales', () => {
    expect(initialsOf('Marc Magasinier')).toBe('MM');
    expect(initialsOf('  rita   de  la Responsable ')).toBe('RD');
    expect(initialsOf('Marc')).toBe('M');
    expect(initialsOf('')).toBe('');
  });

  it('réserve la section « Administration » au responsable', () => {
    const sections = (role: 'MAGASINIER' | 'RESPONSABLE') =>
      menuSectionsFor(role).map((group) => group.section);
    expect(sections('MAGASINIER')).toEqual(['Pilotage', 'Stock', 'Achats']);
    expect(sections('RESPONSABLE')).toEqual(['Pilotage', 'Stock', 'Achats', 'Administration']);
  });
});
