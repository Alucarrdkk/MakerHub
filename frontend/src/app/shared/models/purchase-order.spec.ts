import { Product } from './product';
import {
  isPackMultiple,
  ProposalResult,
  productsAvailableForOrder,
  proposalResultMessage,
  PurchaseOrderDetail,
  PurchaseOrderLine,
} from './purchase-order';

/** Produit minimal pour les tests : seuls l'identifiant et le fournisseur comptent ici. */
function product(id: number, supplierId: number): Product {
  return { id, supplierId } as Product;
}

/** Aides de saisie des bons de commande : conditionnement, produits ajoutables, message des propositions. */
describe('Bons de commande', () => {
  it('reconnaît une quantité multiple du conditionnement', () => {
    expect(isPackMultiple(30, 10)).toBe(true);
    expect(isPackMultiple(25, 10)).toBe(false);
    // Vendu à l'unité : toute quantité convient.
    expect(isPackMultiple(7, 1)).toBe(true);
  });

  it('ne propose que les produits du fournisseur du bon qui n’y sont pas encore', () => {
    const order = {
      supplierId: 1,
      lines: [{ productId: 10 } as PurchaseOrderLine],
    } as PurchaseOrderDetail;
    const products = [product(10, 1), product(11, 1), product(12, 2)];

    expect(productsAvailableForOrder(products, order).map((p) => p.id)).toEqual([11]);
  });

  it('résume le résultat de la génération des propositions', () => {
    const none: ProposalResult = { orders: [], createdLineCount: 0 };
    const some = { orders: [{}, {}], createdLineCount: 5 } as ProposalResult;

    expect(proposalResultMessage(none)).toBe('Aucun produit à commander pour le moment.');
    expect(proposalResultMessage(some)).toBe('2 bon(s) en brouillon, 5 ligne(s) proposée(s).');
  });
});
