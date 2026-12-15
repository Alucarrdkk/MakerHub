import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { AuthService } from '../../core/auth/auth.service';
import { Supplier } from '../../shared/models/supplier';
import { Suppliers } from './suppliers';

const SUPPLIERS_URL = '/api/suppliers';
const supplier: Supplier = {
  id: 5,
  name: 'Matériaux Laser Wallonie',
  email: null,
  phone: null,
  leadTimeDays: 5,
};

/** Fournisseurs : gestion réservée au responsable, consultation seule pour le magasinier. */
describe('Suppliers', () => {
  let fixture: ComponentFixture<Suppliers>;
  let http: HttpTestingController;

  function openAs(isResponsable: boolean): HTMLElement {
    TestBed.configureTestingModule({
      imports: [Suppliers],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { isResponsable: signal(isResponsable) } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    fixture = TestBed.createComponent(Suppliers);
    TestBed.tick();
    http.expectOne(SUPPLIERS_URL).flush([supplier]);
    TestBed.tick();
    return fixture.nativeElement as HTMLElement;
  }

  afterEach(() => http.verify());

  it('magasinier : aucun bouton de gestion, et un sous-titre qui l’explique', () => {
    const page = openAs(false);

    expect(page.textContent).toContain('Matériaux Laser Wallonie');
    expect(page.textContent).not.toContain('Nouveau fournisseur');
    expect(page.querySelector('[aria-label^="Modifier"]')).toBeNull();
    expect(page.querySelector('[aria-label^="Supprimer"]')).toBeNull();
    expect(page.textContent).toContain('Consultation seule');
  });

  it('responsable : création, modification et suppression proposées', () => {
    const page = openAs(true);

    expect(page.textContent).toContain('Nouveau fournisseur');
    expect(page.querySelector('[aria-label="Modifier Matériaux Laser Wallonie"]')).not.toBeNull();
    expect(page.querySelector('[aria-label="Supprimer Matériaux Laser Wallonie"]')).not.toBeNull();
  });

  it('présente le délai du fournisseur comme un délai habituel', () => {
    const page = openAs(false);

    const headers = Array.from(page.querySelectorAll('th')).map((th) => th.textContent?.trim());
    expect(headers).toContain('Délai habituel');
  });
});
