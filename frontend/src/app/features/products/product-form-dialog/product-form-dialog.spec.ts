import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';

import { Product } from '../../../shared/models/product';
import { QUANTITY_MAX } from '../../../shared/models/quantity-limits';
import { ProductFormDialog } from './product-form-dialog';

const SUPPLIERS = [
  { id: 5, name: 'Matériaux Laser Wallonie', email: null, phone: null, leadTimeDays: 5 },
];

/** Produit existant, ouvert en modification, avec un taux de TVA autre que le taux par défaut. */
const existingProduct: Product = {
  id: 7,
  sku: 'BOI-PEU-3MM',
  name: 'Peuplier 3 mm',
  unit: 'panneau',
  currentStock: 40,
  minThreshold: 20,
  packSize: 10,
  unitPrice: 3.2,
  vatRate: 12,
  supplierId: 5,
  supplierName: 'Matériaux Laser Wallonie',
  belowThreshold: false,
};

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
    http.expectOne('/api/suppliers').flush(SUPPLIERS);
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
      vatRate: 21,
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

  it('propose le taux normal (21 %) par défaut et l’envoie à la création', () => {
    const dialog = fixture.componentInstance;
    expect(dialog.form.controls.vatRate.value).toBe(21);
    dialog.form.patchValue({ sku: 'VIS-M3', name: 'Vis M3', unit: 'pièce', unitPrice: 0.05, supplierId: 5 });

    dialog.save();
    const request = http.expectOne('/api/products');
    expect(request.request.method).toBe('POST');
    expect(request.request.body.vatRate).toBe(21);
    request.flush({});
  });

  it('envoie le taux choisi dans le sélecteur', () => {
    fill(0, 1);
    fixture.componentInstance.form.controls.vatRate.setValue(6);

    fixture.componentInstance.save();
    const request = http.expectOne('/api/products');
    expect(request.request.body.vatRate).toBe(6);
    request.flush({});
  });

  it('refuse un taux vide avec un message en français, sans appeler le serveur', () => {
    const dialog = fixture.componentInstance;
    fill(0, 1);
    dialog.form.controls.vatRate.setValue(null);
    dialog.form.markAllAsTouched();
    fixture.detectChanges();

    expect(dialog.form.controls.vatRate.hasError('required')).toBe(true);
    expect((fixture.nativeElement as HTMLElement).textContent).toContain(
      'Le taux de TVA est obligatoire.',
    );
    dialog.save();
    http.expectNone('/api/products');
  });
});

/** Modification : le formulaire reprend le taux du produit et le renvoie avec les autres champs. */
describe('ProductFormDialog (modification)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ProductFormDialog],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: MAT_DIALOG_DATA, useValue: { product: existingProduct } },
        { provide: MatDialogRef, useValue: { disableClose: false, close: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('reprend le taux du produit et l’envoie, modifié, dans le PUT', () => {
    const fixture = TestBed.createComponent(ProductFormDialog);
    TestBed.tick();
    http.expectOne('/api/suppliers').flush(SUPPLIERS);
    const dialog = fixture.componentInstance;
    expect(dialog.form.controls.vatRate.value).toBe(12);

    dialog.form.controls.vatRate.setValue(0);
    dialog.save();
    const request = http.expectOne('/api/products/7');
    expect(request.request.method).toBe('PUT');
    expect(request.request.body.vatRate).toBe(0);
    request.flush(existingProduct);
  });
});
