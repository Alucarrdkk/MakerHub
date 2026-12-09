import { registerLocaleData } from '@angular/common';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import localeFr from '@angular/common/locales/fr';
import { LOCALE_ID, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import type { Mock } from 'vitest';

import { AuthService } from '../../../core/auth/auth.service';
import { CompanyStore } from '../../../core/company.store';
import { Company } from '../../../shared/models/company';
import { ToastService } from '../../../shared/services/toast.service';
import { CompanyCard } from './company-card';

const URL = '/api/company';

registerLocaleData(localeFr);

/** Fiche telle qu'à l'installation (nom par défaut, à compléter), modifiable par test. */
function company(overrides: Partial<Company> = {}): Company {
  return {
    name: 'Mon entreprise',
    addressLine: null,
    postalCode: null,
    city: null,
    country: null,
    vatNumber: null,
    email: null,
    phone: null,
    needsSetup: true,
    updatedAt: null,
    updatedByName: null,
    ...overrides,
  };
}

const COMPLETED = company({
  name: 'Atelier Dupont',
  addressLine: 'Rue des Forges 12',
  postalCode: '4000',
  city: 'Liège',
  country: 'Belgique',
  vatNumber: 'BE0123456789',
  email: 'achats@dupont.be',
  phone: '04 123 45 67',
  needsSetup: false,
  updatedAt: '2026-12-01T09:30:00',
  updatedByName: 'Rita Responsable',
});

/** Carte « Entreprise » : chargement, lecture seule du magasinier, enregistrement et erreurs. */
describe('CompanyCard', () => {
  let fixture: ComponentFixture<CompanyCard>;
  let card: CompanyCard;
  let http: HttpTestingController;
  let toastSuccess: Mock;
  let setName: Mock;
  /** Rôle de l'utilisateur connecté, choisi par chaque test avant de créer la carte. */
  let isResponsable: WritableSignal<boolean>;

  function element(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  /** Texte affiché, espaces regroupés comme le fait le navigateur. */
  function text(): string {
    return (element().textContent ?? '').replace(/\s+/g, ' ');
  }

  function saveButton(): HTMLButtonElement | null {
    return element().querySelector<HTMLButtonElement>('button[type="submit"]');
  }

  /** Crée la carte pour un rôle, sans encore répondre au chargement. */
  function create(responsable: boolean): void {
    isResponsable.set(responsable);
    fixture = TestBed.createComponent(CompanyCard);
    card = fixture.componentInstance;
    fixture.detectChanges();
  }

  function openWith(loaded: Company, responsable = true): void {
    create(responsable);
    http.expectOne(URL).flush(loaded);
    fixture.detectChanges();
  }

  beforeEach(() => {
    toastSuccess = vi.fn();
    setName = vi.fn();
    isResponsable = signal(true);
    TestBed.configureTestingModule({
      imports: [CompanyCard],
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: LOCALE_ID, useValue: 'fr' },
        { provide: AuthService, useValue: { isResponsable } },
        { provide: CompanyStore, useValue: { setName } },
        { provide: ToastService, useValue: { success: toastSuccess, error: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('affiche le chargement, puis la fiche dans le formulaire', () => {
    create(true);
    expect(text()).toContain("Chargement de la fiche de l'entreprise");

    http.expectOne(URL).flush(COMPLETED);
    fixture.detectChanges();

    expect(card.form.getRawValue()).toEqual({
      name: 'Atelier Dupont',
      addressLine: 'Rue des Forges 12',
      postalCode: '4000',
      city: 'Liège',
      country: 'Belgique',
      vatNumber: 'BE0123456789',
      email: 'achats@dupont.be',
      phone: '04 123 45 67',
    });
    expect(text()).toContain('figurent sur les bons de commande envoyés aux fournisseurs');
    expect(text()).toContain('Dernière modification par Rita Responsable le 01/12/2026 à 09:30');
  });

  it('invite le responsable à compléter une fiche jamais renseignée', () => {
    openWith(company());

    expect(text()).toContain("La fiche de l'entreprise n'est pas encore complétée");
    expect(text()).toContain('Fiche jamais modifiée');
  });

  it('n’invite pas à compléter une fiche déjà renseignée', () => {
    openWith(COMPLETED);
    expect(text()).not.toContain('pas encore complétée');
  });

  it('reste en lecture seule pour le magasinier', () => {
    openWith(company(), false);

    expect(card.form.disabled).toBe(true);
    expect(saveButton()).toBeNull();
    expect(text()).toContain("Seul un responsable peut modifier la fiche de l'entreprise.");
    // L'invitation à compléter la fiche ne concerne que celui qui peut la modifier.
    expect(text()).not.toContain('pas encore complétée');
  });

  it('affiche l’erreur de chargement avec un bouton « Réessayer »', () => {
    create(true);
    http
      .expectOne(URL)
      .flush(
        { status: 500, message: 'Erreur interne.', fieldErrors: null },
        { status: 500, statusText: 'Server Error' },
      );
    fixture.detectChanges();

    expect(text()).toContain('Erreur interne.');
    expect(text()).toContain('Réessayer');
  });

  it('désactive « Enregistrer » tant que rien n’a changé ou si la saisie est invalide', () => {
    openWith(COMPLETED);
    expect(saveButton()!.disabled).toBe(true);

    card.form.controls.city.setValue('Namur');
    fixture.detectChanges();
    expect(saveButton()!.disabled).toBe(false);

    card.form.controls.email.setValue('pas-une-adresse');
    fixture.detectChanges();
    expect(saveButton()!.disabled).toBe(true);
  });

  it('applique les limites du serveur et explique l’erreur', () => {
    openWith(COMPLETED);
    const { name, vatNumber } = card.form.controls;

    name.setValue('   ');
    expect(card.errorMessage('name')).toContain("Indiquez le nom de l'entreprise");
    name.setValue('x'.repeat(121));
    expect(card.errorMessage('name')).toBe("Nom de l'entreprise : 120 caractères au maximum.");
    name.setValue('x'.repeat(120));
    expect(name.valid).toBe(true);

    vatNumber.setValue('x'.repeat(31));
    expect(card.errorMessage('vatNumber')).toBe('Numéro de TVA : 30 caractères au maximum.');
  });

  it('envoie la fiche (vides à null), affiche le toast et met à jour le nom du menu', () => {
    openWith(company());
    card.form.controls.name.setValue('  Atelier Dupont ');
    card.form.controls.city.setValue('Liège');
    fixture.detectChanges();
    saveButton()!.click();
    fixture.detectChanges();

    const request = http.expectOne(URL);
    expect(request.request.method).toBe('PUT');
    expect(request.request.body).toEqual({
      name: 'Atelier Dupont',
      addressLine: null,
      postalCode: null,
      city: 'Liège',
      country: null,
      vatNumber: null,
      email: null,
      phone: null,
    });
    expect(saveButton()!.textContent).toContain('Enregistrement…');

    request.flush(
      company({
        name: 'Atelier Dupont',
        city: 'Liège',
        needsSetup: false,
        updatedAt: '2026-12-07T14:05:00',
        updatedByName: 'Rita Responsable',
      }),
    );
    fixture.detectChanges();

    expect(toastSuccess).toHaveBeenCalledWith("Fiche de l'entreprise enregistrée.");
    expect(setName).toHaveBeenCalledWith('Atelier Dupont');
    expect(text()).toContain('Dernière modification par Rita Responsable le 07/12/2026 à 14:05');
    expect(text()).not.toContain('pas encore complétée');
    expect(saveButton()!.disabled).toBe(true);
  });

  it('affiche le message du serveur si l’enregistrement est refusé', () => {
    openWith(COMPLETED);
    card.form.controls.email.setValue('achats@dupont.com');
    card.save();
    http.expectOne(URL).flush(
      {
        status: 400,
        message: 'Données invalides.',
        fieldErrors: { email: "L'adresse e-mail n'est pas valide" },
      },
      { status: 400, statusText: 'Bad Request' },
    );
    fixture.detectChanges();

    expect(text()).toContain('Données invalides.');
    expect(text()).toContain("L'adresse e-mail n'est pas valide");
    expect(toastSuccess).not.toHaveBeenCalled();
    expect(setName).not.toHaveBeenCalled();
    expect(card.form.controls.email.value).toBe('achats@dupont.com');
  });

  it('« Annuler les modifications » remet la fiche chargée', () => {
    openWith(COMPLETED);
    card.form.controls.phone.setValue('');
    card.discardChanges();
    fixture.detectChanges();

    expect(card.form.controls.phone.value).toBe('04 123 45 67');
    expect(saveButton()!.disabled).toBe(true);
  });
});
