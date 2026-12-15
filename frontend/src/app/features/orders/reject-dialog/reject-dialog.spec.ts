import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';

import { PurchaseOrderDetail } from '../../../shared/models/purchase-order';
import { ToastService } from '../../../shared/services/toast.service';
import { RejectDialog } from './reject-dialog';

const REJECT_URL = '/api/purchase-orders/412/reject';

/** Dialogue de refus : motif obligatoire (mêmes bornes que le backend), envoi, erreurs 400 et 409. */
describe('RejectDialog', () => {
  let fixture: ComponentFixture<RejectDialog>;
  let dialog: RejectDialog;
  let http: HttpTestingController;
  /** Valeurs avec lesquelles le dialogue s'est fermé (undefined : fermé sans résultat). */
  let closedWith: (PurchaseOrderDetail | undefined)[];
  let toastErrors: unknown[];

  const order = { id: 412, reference: 'BC-2026-0412' } as PurchaseOrderDetail;

  beforeEach(() => {
    closedWith = [];
    toastErrors = [];
    TestBed.configureTestingModule({
      imports: [RejectDialog],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: MAT_DIALOG_DATA, useValue: order },
        {
          provide: MatDialogRef,
          useValue: {
            disableClose: false,
            close: (result?: PurchaseOrderDetail) => closedWith.push(result),
          },
        },
        { provide: ToastService, useValue: { error: (error: unknown) => toastErrors.push(error) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(RejectDialog);
    dialog = fixture.componentInstance;
    TestBed.tick();
  });

  afterEach(() => http.verify());

  function text(): string {
    return (fixture.nativeElement as HTMLElement).textContent ?? '';
  }

  it('affiche la référence du bon dans le titre', () => {
    expect(text()).toContain('Refuser le bon BC-2026-0412');
  });

  it('refuse un motif vide ou fait d’espaces, sans rien envoyer', () => {
    dialog.form.controls.reason.setValue('   ');
    dialog.save();

    expect(dialog.form.controls.reason.hasError('blank')).toBe(true);
    http.expectNone(REJECT_URL);
  });

  it('refuse un motif de plus de 500 caractères', () => {
    dialog.form.controls.reason.setValue('x'.repeat(501));
    dialog.save();

    expect(dialog.form.controls.reason.hasError('maxlength')).toBe(true);
    http.expectNone(REJECT_URL);

    dialog.form.controls.reason.setValue('x'.repeat(500));
    expect(dialog.form.controls.reason.valid).toBe(true);
  });

  it('compte les caractères saisis', () => {
    dialog.form.controls.reason.setValue('Trop cher');
    TestBed.tick();

    expect(text()).toContain('9 / 500');
  });

  it('envoie le motif sans espaces autour et se ferme avec le bon renvoyé en brouillon', () => {
    dialog.form.controls.reason.setValue('  150 panneaux, c’est trop.  ');
    dialog.save();

    const request = http.expectOne(REJECT_URL);
    expect(request.request.body).toEqual({ reason: '150 panneaux, c’est trop.' });
    const rejected = { ...order, status: 'DRAFT' } as PurchaseOrderDetail;
    request.flush(rejected);

    expect(closedWith).toEqual([rejected]);
  });

  it('reste ouvert et affiche le message sur une erreur de saisie (400)', () => {
    dialog.form.controls.reason.setValue('Motif');
    dialog.save();
    http.expectOne(REJECT_URL).flush(
      {
        status: 400,
        message: 'Données invalides',
        fieldErrors: { reason: 'Le motif du refus est obligatoire' },
      },
      { status: 400, statusText: 'Bad Request' },
    );
    TestBed.tick();

    expect(closedWith).toEqual([]);
    expect(dialog.saveError()).toBe('Données invalides Le motif du refus est obligatoire');
    expect(dialog.saving()).toBe(false);
  });

  it('se ferme sans résultat si le bon a changé entre-temps (409), pour que la page le recharge', () => {
    dialog.form.controls.reason.setValue('Motif');
    dialog.save();
    http
      .expectOne(REJECT_URL)
      .flush(
        { status: 409, message: 'Le bon a déjà été traité.', fieldErrors: null },
        { status: 409, statusText: 'Conflict' },
      );

    expect(closedWith).toEqual([undefined]);
    expect(toastErrors).toHaveLength(1);
  });
});
