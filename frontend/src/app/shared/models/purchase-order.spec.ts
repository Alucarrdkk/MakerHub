import { Product } from './product';
import {
  buildReceptionRequest,
  completesOrder,
  daysLate,
  daysLateLabel,
  hasReception,
  isExportable,
  isPackMultiple,
  isReceivable,
  linesToReceive,
  PURCHASE_ORDER_STATUS_BADGES,
  ProposalResult,
  productsAvailableForOrder,
  proposalResultMessage,
  PurchaseOrderDetail,
  PurchaseOrderLine,
  receivedUnits,
} from './purchase-order';

/** Produit minimal pour les tests : seuls l'identifiant et le fournisseur comptent ici. */
function product(id: number, supplierId: number): Product {
  return { id, supplierId } as Product;
}

/** Ligne minimale : seules les quantités reçue et restante (calculée par le backend) comptent ici. */
function line(id: number, quantityReceived: number, remainingQuantity: number): PurchaseOrderLine {
  return { id, quantityReceived, remainingQuantity } as PurchaseOrderLine;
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

/** Réception d'une livraison : statuts réceptionnables ou exportables, lignes attendues, requête et résumé. */
describe('Réception des bons de commande', () => {
  // Ligne 1 : rien reçu ; ligne 2 : reçue en partie ; ligne 3 : entièrement reçue.
  const order = { lines: [line(1, 0, 10), line(2, 5, 15), line(3, 8, 0)] } as PurchaseOrderDetail;

  it('ne réceptionne qu’un bon validé ou reçu partiellement', () => {
    expect(isReceivable('VALIDATED')).toBe(true);
    expect(isReceivable('PARTIALLY_RECEIVED')).toBe(true);
    expect(isReceivable('DRAFT')).toBe(false);
    expect(isReceivable('RECEIVED')).toBe(false);
    expect(isReceivable('CLOSED')).toBe(false);
    expect(isReceivable('CANCELLED')).toBe(false);
  });

  it('n’exporte en PDF qu’un bon validé, reçu (en partie ou non) ou soldé', () => {
    expect(isExportable('VALIDATED')).toBe(true);
    expect(isExportable('PARTIALLY_RECEIVED')).toBe(true);
    expect(isExportable('RECEIVED')).toBe(true);
    expect(isExportable('CLOSED')).toBe(true);
    expect(isExportable('DRAFT')).toBe(false);
    expect(isExportable('CANCELLED')).toBe(false);
  });

  it('ne propose que les lignes encore attendues', () => {
    expect(linesToReceive(order).map((l) => l.id)).toEqual([1, 2]);
  });

  it('détecte qu’une réception a déjà eu lieu', () => {
    expect(hasReception(order)).toBe(true);
    expect(hasReception({ lines: [line(1, 0, 10)] } as PurchaseOrderDetail)).toBe(false);
  });

  it('n’envoie pas les lignes à zéro ou laissées vides', () => {
    const request = buildReceptionRequest([
      { lineId: 1, quantity: 4 },
      { lineId: 2, quantity: 0 },
      { lineId: 3, quantity: null },
    ]);

    expect(request).toEqual({ lines: [{ lineId: 1, quantity: 4 }] });
  });

  it('additionne les unités reçues', () => {
    expect(receivedUnits({ lines: [{ lineId: 1, quantity: 4 }, { lineId: 2, quantity: 6 }] })).toBe(10);
  });

  it('sait si la réception solde tout le reste du bon', () => {
    const everything = { lines: [{ lineId: 1, quantity: 10 }, { lineId: 2, quantity: 15 }] };
    const partOfIt = { lines: [{ lineId: 1, quantity: 10 }, { lineId: 2, quantity: 14 }] };
    const oneLineOnly = { lines: [{ lineId: 1, quantity: 10 }] };

    expect(completesOrder(order, everything)).toBe(true);
    expect(completesOrder(order, partOfIt)).toBe(false);
    expect(completesOrder(order, oneLineOnly)).toBe(false);
  });
});

/** Retard de livraison affiché sur le tableau de bord : jours du calendrier, quelle que soit l'heure. */
describe('Retard de livraison', () => {
  it('compte les jours du calendrier écoulés depuis la date prévue', () => {
    expect(daysLate('2026-11-07', new Date(2026, 10, 10, 8, 30))).toBe(3);
    // Tard le soir comme tôt le matin : c'est le jour qui compte, pas l'heure.
    expect(daysLate('2026-11-09', new Date(2026, 10, 10, 23, 59))).toBe(1);
    expect(daysLate('2026-11-09', new Date(2026, 10, 10, 0, 1))).toBe(1);
  });

  it('ne compte aucun retard tant que la date prévue n’est pas dépassée', () => {
    expect(daysLate('2026-11-10', new Date(2026, 10, 10, 18, 0))).toBe(0);
    expect(daysLate('2026-11-15', new Date(2026, 10, 10))).toBe(0);
  });

  it('traverse un changement de mois et d’heure (fin octobre)', () => {
    expect(daysLate('2026-10-24', new Date(2026, 10, 2))).toBe(9);
  });

  it('formule le retard en toutes lettres', () => {
    expect(daysLateLabel(1)).toBe('1 jour de retard');
    expect(daysLateLabel(4)).toBe('4 jours de retard');
    expect(daysLateLabel(0)).toBe('En retard');
  });

  it('affiche un bon reçu en vert et un bon annulé en rouge', () => {
    expect(PURCHASE_ORDER_STATUS_BADGES.RECEIVED).toBe('badge--success');
    expect(PURCHASE_ORDER_STATUS_BADGES.CANCELLED).toBe('badge--error');
  });
});
