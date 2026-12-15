import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeFr from '@angular/common/locales/fr';
import { computed, DEFAULT_CURRENCY_CODE, LOCALE_ID, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { MatDialog } from '@angular/material/dialog';
import { provideRouter } from '@angular/router';
import { RouterTestingHarness } from '@angular/router/testing';
import { of } from 'rxjs';

import { AuthService } from '../../../core/auth/auth.service';
import { PurchaseOrderDetail } from '../../../shared/models/purchase-order';
import { Role, User } from '../../../shared/models/user';
import { ToastService } from '../../../shared/services/toast.service';
import { OrderDetail } from './order-detail';

const ORDER_URL = '/api/purchase-orders/412';

registerLocaleData(localeFr);

/** Bon de démo du circuit d'approbation (569,00 € pour un seuil de 500,00 €), modifiable par test. */
function order(overrides: Partial<PurchaseOrderDetail> = {}): PurchaseOrderDetail {
  return {
    id: 412,
    reference: 'BC-2026-0412',
    supplierId: 5,
    supplierName: 'Matériaux Laser Wallonie',
    status: 'DRAFT',
    createdAt: '2026-11-28T08:12:40Z',
    validatedAt: null,
    expectedDeliveryDate: null,
    late: false,
    lineCount: 1,
    totalAmount: 569,
    submittedAt: null,
    createdByName: 'Marc Magasinier',
    supplierEmail: null,
    leadTimeDays: 5,
    submittedByName: null,
    validatedByName: null,
    rejectedAt: null,
    rejectedByName: null,
    rejectionReason: null,
    approvalRequired: true,
    approvalThreshold: 500,
    lines: [
      {
        id: 1,
        productId: 7,
        sku: 'BOI-PEU-3MM',
        name: 'Peuplier 3 mm',
        unit: 'panneau',
        packSize: 10,
        quantityOrdered: 150,
        quantityReceived: 0,
        remainingQuantity: 150,
        unitPrice: 3.2,
        vatRate: 6,
        lineTotal: 480,
        justification: null,
      },
    ],
    ...overrides,
  };
}

/**
 * Détail d'un bon : boutons selon le rôle et le statut, bandeaux du circuit d'approbation,
 * et rechargement du bon quand le serveur refuse une action (403).
 */
describe('OrderDetail', () => {
  let http: HttpTestingController;
  let harness: RouterTestingHarness;
  const currentUser = signal<User | null>(null);

  async function openAs(role: Role, shown: PurchaseOrderDetail): Promise<void> {
    currentUser.set({ id: 1, username: 'user', fullName: 'Utilisateur', role });
    harness = await RouterTestingHarness.create();
    await harness.navigateByUrl('/orders/412', OrderDetail);
    http.expectOne(ORDER_URL).flush(shown);
    harness.detectChanges();
  }

  function text(): string {
    return harness.routeNativeElement?.textContent ?? '';
  }

  /** Contenu de la case « Livraison prévue » de la carte d'en-tête, espaces normalisés. */
  function deliveryCell(): string {
    const cells = Array.from(harness.routeNativeElement?.querySelectorAll('.info-grid > div') ?? []);
    const cell = cells.find((div) =>
      div.querySelector('dt')?.textContent?.includes('Livraison prévue'),
    );
    return (cell?.querySelector('dd')?.textContent ?? '').replace(/\s+/g, ' ').trim();
  }

  function button(label: string): HTMLButtonElement | undefined {
    return Array.from(harness.routeNativeElement?.querySelectorAll('button') ?? []).find((b) =>
      b.textContent?.includes(label),
    );
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([{ path: 'orders/:id', component: OrderDetail }]),
        {
          provide: AuthService,
          useValue: {
            currentUser,
            isResponsable: computed(() => currentUser()?.role === 'RESPONSABLE'),
          },
        },
        // Toute confirmation est acceptée : on teste ce qui suit, pas la boîte de dialogue elle-même.
        { provide: MatDialog, useValue: { open: () => ({ afterClosed: () => of(true) }) } },
        { provide: ToastService, useValue: { success: () => {}, error: () => {} } },
        // Format français des montants, comme dans app.config.ts (« 500,00 € »).
        { provide: LOCALE_ID, useValue: 'fr' },
        { provide: DEFAULT_CURRENCY_CODE, useValue: 'EUR' },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('affiche le taux de TVA figé de chaque ligne, sans montant TVAC', async () => {
    await openAs('MAGASINIER', order());

    const headers = Array.from(harness.routeNativeElement?.querySelectorAll('th') ?? []).map((th) =>
      th.textContent?.trim(),
    );
    expect(headers).toContain('TVA');
    const cells = Array.from(harness.routeNativeElement?.querySelectorAll('td') ?? []).map((td) =>
      td.textContent?.replace(/\s/g, ' ').trim(),
    );
    expect(cells).toContain('6 %');
    // Le total reste HTVA : 480,00 € de la ligne, aucun montant majoré de la TVA (508,80 €).
    expect(text()).not.toContain('508,80');
  });

  it('brouillon avec lignes : délai de sa ligne la plus longue, sous « Livraison prévue »', async () => {
    await openAs('MAGASINIER', order({ leadTimeDays: 8 }));

    expect(deliveryCell()).toContain('Délai : 8 jour(s) (ligne la plus longue)');
  });

  it('brouillon sans ligne : aucun délai affiché', async () => {
    await openAs('MAGASINIER', order({ leadTimeDays: 0, lineCount: 0, lines: [] }));

    expect(text()).not.toContain('Délai :');
  });

  it('magasinier, brouillon au-delà du seuil : « Soumettre à approbation » au lieu de « Valider »', async () => {
    await openAs('MAGASINIER', order());

    expect(button('Soumettre à approbation')).toBeDefined();
    expect(button('Valider le bon')).toBeUndefined();
    // Seuil affiché tel que renvoyé par le serveur.
    expect(text()).toMatch(/Au-delà de 500,00\s€, un responsable doit approuver ce bon/);
  });

  it('responsable, brouillon au-delà du seuil : il le valide directement', async () => {
    await openAs('RESPONSABLE', order());

    expect(button('Valider le bon')).toBeDefined();
    expect(button('Soumettre à approbation')).toBeUndefined();
  });

  it('magasinier, brouillon sous le seuil : il le valide lui-même', async () => {
    await openAs('MAGASINIER', order({ approvalRequired: false, totalAmount: 409 }));

    expect(button('Valider le bon')).toBeDefined();
    expect(button('Soumettre à approbation')).toBeUndefined();
  });

  it('brouillon refusé : bandeau avec l’auteur, la date et le motif', async () => {
    await openAs(
      'MAGASINIER',
      order({
        rejectedAt: '2026-11-30T07:41:12Z',
        rejectedByName: 'Rita Responsable',
        rejectionReason: '150 panneaux, c’est trop.',
      }),
    );

    expect(text()).toContain('Refusé par Rita Responsable le 30/11/2026');
    expect(text()).toContain('« 150 panneaux, c’est trop. »');
    expect(text()).toContain('corrigez le bon puis validez-le ou soumettez-le de nouveau');
  });

  it('brouillon refusé vu par le responsable : pas d’invitation à corriger le bon', async () => {
    await openAs(
      'RESPONSABLE',
      order({
        rejectedAt: '2026-11-30T07:41:12Z',
        rejectedByName: 'Rita Responsable',
        rejectionReason: 'Trop cher.',
      }),
    );

    expect(text()).toContain('Refusé par Rita Responsable');
    expect(text()).toContain('revenu en brouillon pour être corrigé par le magasinier');
    expect(text()).not.toContain('corrigez le bon');
  });

  it('refus → nouvelle soumission → retrait : le brouillon n’affiche plus l’ancien refus', async () => {
    await openAs(
      'MAGASINIER',
      order({
        submittedAt: '2026-11-30T10:00:00Z',
        rejectedAt: '2026-11-30T07:41:12Z',
        rejectedByName: 'Rita Responsable',
        rejectionReason: 'Trop cher.',
      }),
    );

    expect(text()).not.toContain('Refusé par');
  });

  it('responsable, bon à approuver : approuver ou refuser, avec l’auteur et le montant', async () => {
    await openAs(
      'RESPONSABLE',
      order({
        status: 'PENDING_APPROVAL',
        submittedAt: '2026-11-29T09:05:00Z',
        submittedByName: 'Marc Magasinier',
      }),
    );

    expect(button('Approuver')).toBeDefined();
    expect(button('Refuser')).toBeDefined();
    expect(button('Retirer la demande')).toBeUndefined();
    expect(button('Ajouter une ligne')).toBeUndefined();
    expect(text()).toMatch(
      /Soumis par Marc Magasinier le 29\/11\/2026 .* pour 569,00\s€ \(seuil : 500,00\s€\)/,
    );
  });

  it('magasinier, bon à approuver : il attend, et peut seulement retirer sa demande', async () => {
    await openAs(
      'MAGASINIER',
      order({ status: 'PENDING_APPROVAL', submittedAt: '2026-11-29T09:05:00Z' }),
    );

    expect(button('Retirer la demande')).toBeDefined();
    expect(button('Approuver')).toBeUndefined();
    expect(button('Supprimer le brouillon')).toBeUndefined();
    expect(text()).toContain("en attente de l'approbation d'un responsable");
  });

  const validated = order({
    status: 'VALIDATED',
    validatedAt: '2026-11-30T08:12:00Z',
    validatedByName: 'Rita Responsable',
    expectedDeliveryDate: '2026-12-05',
  });

  it('bon validé, magasinier : réception mais pas d’annulation ; auteur de la validation affiché', async () => {
    await openAs('MAGASINIER', validated);

    expect(button('Annuler le bon')).toBeUndefined();
    expect(button('Réceptionner la livraison')).toBeDefined();
    expect(text()).toContain('par Rita Responsable');
  });

  it('bon validé : délai fixé à la validation, sous la date prévue', async () => {
    await openAs('MAGASINIER', { ...validated, leadTimeDays: 8 });

    expect(deliveryCell()).toContain('Délai : 8 jour(s) (fixé à la validation)');
    expect(text()).not.toContain('ligne la plus longue');
  });

  it('bon validé, responsable : il peut l’annuler', async () => {
    await openAs('RESPONSABLE', validated);

    expect(button('Annuler le bon')).toBeDefined();
  });

  it('recharge le bon quand le serveur refuse l’action (403)', async () => {
    await openAs('MAGASINIER', order());

    button('Soumettre à approbation')?.click();
    http
      .expectOne(`${ORDER_URL}/submit`)
      .flush(
        { status: 403, message: 'Accès refusé : droits insuffisants', fieldErrors: null },
        { status: 403, statusText: 'Forbidden' },
      );

    // Le bon est relu pour afficher son état réel et les boutons qui restent permis.
    http.expectOne(ORDER_URL).flush(order({ approvalRequired: false }));
    harness.detectChanges();
    expect(button('Valider le bon')).toBeDefined();
  });
});
