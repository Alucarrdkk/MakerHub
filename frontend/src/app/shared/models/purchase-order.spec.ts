import { Product } from './product';
import {
  availableActions,
  buildReceptionRequest,
  completesOrder,
  daysLate,
  daysLateLabel,
  hasReception,
  isExportable,
  isPackMultiple,
  isReceivable,
  isRejectionLatestDecision,
  linesToReceive,
  OrderActions,
  orderInPreparationFor,
  parseStatusParam,
  PURCHASE_ORDER_STATUS_BADGES,
  PURCHASE_ORDER_STATUS_LABELS,
  ProposalResult,
  productsAvailableForOrder,
  proposalResultMessage,
  PurchaseOrderDetail,
  PurchaseOrderLine,
  PurchaseOrderStatus,
  PurchaseOrderSummary,
  receivedUnits,
} from './purchase-order';
import { Role } from './user';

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

/**
 * Boutons d'un bon selon le statut et le rôle : une vérification par ligne du tableau §9.2 de la conception
 * (docs/architecture/approbation-des-bons.md), pour les deux rôles. Le serveur applique les mêmes règles.
 */
describe('Actions possibles sur un bon (availableActions)', () => {
  /** Bon minimal : seuls le statut et le dépassement du seuil comptent ici. */
  function order(status: PurchaseOrderStatus, approvalRequired = false): PurchaseOrderDetail {
    return { status, approvalRequired } as PurchaseOrderDetail;
  }

  /** Noms des actions permises, triés : un tableau se compare plus lisiblement qu'un objet de 11 booléens. */
  function allowed(status: PurchaseOrderStatus, role: Role, approvalRequired = false): string[] {
    const actions: OrderActions = availableActions(order(status, approvalRequired), role);
    return Object.entries(actions)
      .filter(([, permitted]) => permitted)
      .map(([name]) => name)
      .sort();
  }

  it('brouillon sous le seuil : les deux rôles le modifient, le suppriment et le valident', () => {
    for (const role of ['MAGASINIER', 'RESPONSABLE'] as const) {
      expect(allowed('DRAFT', role)).toEqual(['delete', 'edit', 'validate']);
    }
  });

  it('brouillon au-delà du seuil : le magasinier soumet au lieu de valider', () => {
    expect(allowed('DRAFT', 'MAGASINIER', true)).toEqual(['delete', 'edit', 'submit']);
  });

  it('brouillon au-delà du seuil : le responsable le valide directement', () => {
    expect(allowed('DRAFT', 'RESPONSABLE', true)).toEqual(['delete', 'edit', 'validate']);
  });

  it('bon à approuver : le magasinier peut seulement retirer sa demande', () => {
    expect(allowed('PENDING_APPROVAL', 'MAGASINIER', true)).toEqual(['withdraw']);
  });

  it('bon à approuver : le responsable approuve ou refuse, sans pouvoir le modifier', () => {
    expect(allowed('PENDING_APPROVAL', 'RESPONSABLE', true)).toEqual(['approve', 'reject']);
  });

  it('bon validé : seul le responsable peut l’annuler', () => {
    expect(allowed('VALIDATED', 'MAGASINIER')).toEqual(['exportPdf', 'receive']);
    expect(allowed('VALIDATED', 'RESPONSABLE')).toEqual(['cancel', 'exportPdf', 'receive']);
  });

  it('bon reçu partiellement : PDF, solde et réception pour les deux rôles', () => {
    for (const role of ['MAGASINIER', 'RESPONSABLE'] as const) {
      expect(allowed('PARTIALLY_RECEIVED', role)).toEqual(['close', 'exportPdf', 'receive']);
    }
  });

  it('bon reçu ou soldé : PDF seulement', () => {
    for (const role of ['MAGASINIER', 'RESPONSABLE'] as const) {
      expect(allowed('RECEIVED', role)).toEqual(['exportPdf']);
      expect(allowed('CLOSED', role)).toEqual(['exportPdf']);
    }
  });

  it('bon annulé : aucune action', () => {
    for (const role of ['MAGASINIER', 'RESPONSABLE'] as const) {
      expect(allowed('CANCELLED', role)).toEqual([]);
    }
  });

  it('le seuil ne change rien une fois le bon validé (montant figé)', () => {
    expect(allowed('VALIDATED', 'MAGASINIER', true)).toEqual(['exportPdf', 'receive']);
  });
});

/** Statut « à approuver » : libellé, pastille et lecture du filtre dans l'URL. */
describe('Statut à approuver', () => {
  it('a un libellé et une pastille d’avertissement', () => {
    expect(PURCHASE_ORDER_STATUS_LABELS.PENDING_APPROVAL).toBe('À approuver');
    expect(PURCHASE_ORDER_STATUS_BADGES.PENDING_APPROVAL).toBe('badge--warning');
  });

  it('ne reçoit ni réception ni PDF : il n’a pas été envoyé au fournisseur', () => {
    expect(isReceivable('PENDING_APPROVAL')).toBe(false);
    expect(isExportable('PENDING_APPROVAL')).toBe(false);
  });

  it('lit un statut connu dans l’URL et ignore le reste', () => {
    expect(parseStatusParam('PENDING_APPROVAL')).toBe('PENDING_APPROVAL');
    expect(parseStatusParam('DRAFT')).toBe('DRAFT');
    expect(parseStatusParam(null)).toBeNull();
    expect(parseStatusParam('pending_approval')).toBeNull();
    expect(parseStatusParam('toString')).toBeNull();
  });
});

/** Bandeau de refus et bon déjà en préparation chez un fournisseur. */
describe('Refus et bons en préparation', () => {
  function decisions(submittedAt: string | null, rejectedAt: string | null): PurchaseOrderDetail {
    return { submittedAt, rejectedAt } as PurchaseOrderDetail;
  }

  it('montre le refus quand il est la dernière décision sur le bon', () => {
    expect(isRejectionLatestDecision(decisions('2026-11-29T09:05:00Z', '2026-11-30T07:41:12Z'))).toBe(true);
    // Refus enregistré sans soumission connue (compte supprimé, données anciennes) : toujours affiché.
    expect(isRejectionLatestDecision(decisions(null, '2026-11-30T07:41:12Z'))).toBe(true);
  });

  it('ne montre plus le refus après une nouvelle soumission, même retirée ensuite', () => {
    expect(isRejectionLatestDecision(decisions('2026-11-30T10:00:00Z', '2026-11-30T07:41:12Z'))).toBe(false);
    expect(isRejectionLatestDecision(decisions('2026-11-30T10:00:00Z', null))).toBe(false);
  });

  it('compare les instants, pas le texte (décimales de secondes différentes)', () => {
    expect(
      isRejectionLatestDecision(decisions('2026-11-30T07:41:12.500000Z', '2026-11-30T07:41:12.6Z')),
    ).toBe(true);
  });

  it('retrouve le brouillon ou le bon à approuver de ce fournisseur, et lui seul', () => {
    const orders = [
      { id: 1, supplierId: 5, status: 'VALIDATED' },
      { id: 2, supplierId: 6, status: 'DRAFT' },
      { id: 3, supplierId: 5, status: 'PENDING_APPROVAL' },
    ] as PurchaseOrderSummary[];

    expect(orderInPreparationFor(orders, 5)?.id).toBe(3);
    expect(orderInPreparationFor(orders, 6)?.id).toBe(2);
    expect(orderInPreparationFor(orders, 7)).toBeNull();
  });
});
