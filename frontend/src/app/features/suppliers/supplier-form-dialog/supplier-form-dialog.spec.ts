import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MAT_DIALOG_DATA, MatDialogRef } from '@angular/material/dialog';

import { SupplierFormDialog } from './supplier-form-dialog';

/** Formulaire fournisseur : son délai n'est plus qu'un délai habituel, proposé aux nouveaux produits. */
describe('SupplierFormDialog', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [SupplierFormDialog],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: MAT_DIALOG_DATA, useValue: { supplier: null } },
        { provide: MatDialogRef, useValue: { disableClose: false, close: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('libelle le champ « Délai habituel » et explique son rôle', () => {
    const fixture = TestBed.createComponent(SupplierFormDialog);
    fixture.detectChanges();

    const text = (fixture.nativeElement as HTMLElement).textContent ?? '';
    expect(text).toContain('Délai habituel (jours)');
    expect(text).toContain('Proposé par défaut pour ses nouveaux produits.');
  });

  it('envoie le délai habituel dans le POST', () => {
    const fixture = TestBed.createComponent(SupplierFormDialog);
    const dialog = fixture.componentInstance;
    dialog.form.setValue({ name: 'Bois & Co', email: '', phone: '', leadTimeDays: 4 });

    dialog.save();
    const request = http.expectOne('/api/suppliers');
    expect(request.request.method).toBe('POST');
    expect(request.request.body.leadTimeDays).toBe(4);
    request.flush({});
  });
});
