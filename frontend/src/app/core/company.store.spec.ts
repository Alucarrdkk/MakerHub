import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal, WritableSignal } from '@angular/core';
import { TestBed } from '@angular/core/testing';

import { Company } from '../shared/models/company';
import { User } from '../shared/models/user';
import { AuthService } from './auth/auth.service';
import { CompanyStore } from './company.store';

const URL = '/api/company';

const RITA: User = { id: 1, username: 'rita', fullName: 'Rita Responsable', role: 'RESPONSABLE' };
const MARC: User = { id: 2, username: 'marc', fullName: 'Marc Magasinier', role: 'MAGASINIER' };

function company(name: string): Company {
  return {
    name,
    addressLine: null,
    postalCode: null,
    city: null,
    country: null,
    vatNumber: null,
    email: null,
    phone: null,
    needsSetup: false,
    updatedAt: null,
    updatedByName: null,
  };
}

/** Nom de l'entreprise : suit la session (chargé à la connexion, vidé à la déconnexion). */
describe('CompanyStore', () => {
  let store: CompanyStore;
  let http: HttpTestingController;
  let currentUser: WritableSignal<User | null>;

  /** Change l'utilisateur connecté puis laisse l'effet du store réagir. */
  function connect(user: User | null): void {
    currentUser.set(user);
    TestBed.tick();
  }

  beforeEach(() => {
    currentUser = signal<User | null>(null);
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: { currentUser } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(CompanyStore);
    TestBed.tick();
  });

  afterEach(() => http.verify());

  it('ne charge rien tant que personne n’est connecté', () => {
    http.expectNone(URL);
    expect(store.companyName()).toBeNull();
  });

  it('charge le nom une fois l’utilisateur connecté', () => {
    connect(RITA);
    http.expectOne(URL).flush(company('Atelier Dupont'));

    expect(store.companyName()).toBe('Atelier Dupont');
  });

  it('ne relit pas la fiche quand le même utilisateur est relu (nom de compte modifié)', () => {
    connect(RITA);
    http.expectOne(URL).flush(company('Atelier Dupont'));

    connect({ ...RITA, fullName: 'Rita Dupont' });
    http.expectNone(URL);
  });

  it('vide le nom à la déconnexion et le relit pour le compte suivant', () => {
    connect(RITA);
    http.expectOne(URL).flush(company('Atelier Dupont'));

    connect(null);
    expect(store.companyName()).toBeNull();

    connect(MARC);
    http.expectOne(URL).flush(company('Atelier Dupont'));
    expect(store.companyName()).toBe('Atelier Dupont');
  });

  it('ignore une réponse arrivée après la déconnexion', () => {
    connect(RITA);
    const pending = http.expectOne(URL);

    connect(null);
    expect(pending.cancelled).toBe(true);
    expect(store.companyName()).toBeNull();
  });

  it('n’affiche rien si la lecture échoue', () => {
    connect(MARC);
    http
      .expectOne(URL)
      .flush(
        { status: 500, message: 'Erreur interne.', fieldErrors: null },
        { status: 500, statusText: 'Server Error' },
      );

    expect(store.companyName()).toBeNull();
  });

  it('prend le nouveau nom après un enregistrement', () => {
    connect(RITA);
    http.expectOne(URL).flush(company('Mon entreprise'));

    store.setName('Atelier Dupont');
    expect(store.companyName()).toBe('Atelier Dupont');
  });
});
