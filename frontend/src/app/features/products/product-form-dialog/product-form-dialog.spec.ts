import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';

import { QUANTITY_MAX } from '../../../shared/models/quantity-limits';
import { ProductFormDialog } from './product-form-dialog';

/** Formulaire produit : bornes du seuil minimum et du conditionnement, alignées sur le backend. */
describe('ProductFormDialog', () => {
  let fixture: ComponentFixture<ProductFormDialog>;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ProductFormDialog],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: MAT_DIALOG_DATA, useValue: { product: null } },
        { provide: MatDialogRef, useValue: { disableClose: false, close: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(ProductFormDialog);
    TestBed.tick();
    http
      .expectOne('/api/suppliers')
      .flush([{ id: 5, name: 'Matériaux Laser Wallonie', email: null, phone: null, leadTimeDays: 5 }]);
  });

  afterEach(() => http.verify());

  /** Remplit un formulaire valide, puis applique les valeurs à tester. */
  function fill(minThreshold: number, packSize: number): void {
    fixture.componentInstance.form.setValue({
      sku: 'VIS-M3',
      name: 'Vis M3',
      unit: 'pièce',
      minThreshold,
      packSize,
      unitPrice: 0.05,
      supplierId: 5,
    });
  }

  it('accepte un seuil et un conditionnement égaux au plafond', () => {
    fill(QUANTITY_MAX, QUANTITY_MAX);
    expect(fixture.componentInstance.form.valid).toBe(true);
  });

  it('refuse un seuil ou un conditionnement au-delà du plafond, sans appeler le serveur', () => {
    const dialog = fixture.componentInstance;
    fill(QUANTITY_MAX + 1, QUANTITY_MAX + 1);
    expect(dialog.form.controls.minThreshold.hasError('max')).toBe(true);
    expect(dialog.form.controls.packSize.hasError('max')).toBe(true);

    dialog.save();
    http.expectNone('/api/products');
  });

  it('affiche un message en français pour chaque dépassement', () => {
    fill(QUANTITY_MAX + 1, QUANTITY_MAX + 1);
    // Les mat-error ne s'affichent qu'après interaction : on marque les champs comme touchés.
    fixture.componentInstance.form.markAllAsTouched();
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Le seuil ne peut pas dépasser');
    expect(text).toContain('Le conditionnement ne peut pas dépasser');
  });
});
