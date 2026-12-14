import { Component, signal, WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';

import { AuthService } from '../core/auth/auth.service';
import { CompanyStore } from '../core/company.store';
import { User } from '../shared/models/user';
import { Layout } from './layout';
import { NotificationBell } from './notification-bell/notification-bell';

/** Remplace la cloche, testée à part : elle interroge le serveur à intervalles réguliers. */
@Component({ selector: 'app-notification-bell', template: '' })
class NotificationBellStub {}

const RITA: User = { id: 1, username: 'rita', fullName: 'Rita Responsable', role: 'RESPONSABLE' };

/** Coquille : nom de l'entreprise cliente sous le logo Prévistock. */
describe('Layout', () => {
  let fixture: ComponentFixture<Layout>;
  let companyName: WritableSignal<string | null>;

  function brand(): HTMLElement {
    return (fixture.nativeElement as HTMLElement).querySelector<HTMLElement>('app-sidebar-brand')!;
  }

  beforeEach(() => {
    companyName = signal<string | null>(null);
    TestBed.configureTestingModule({
      imports: [Layout],
      providers: [
        provideRouter([]),
        {
          provide: AuthService,
          useValue: { currentUser: signal(RITA), logout: vi.fn() },
        },
        { provide: CompanyStore, useValue: { companyName } },
      ],
    });
    TestBed.overrideComponent(Layout, {
      remove: { imports: [NotificationBell] },
      add: { imports: [NotificationBellStub] },
    });
    fixture = TestBed.createComponent(Layout);
    fixture.detectChanges();
  });

  it('n’affiche rien sous le logo tant que le nom n’est pas connu', () => {
    expect(brand().querySelector('app-logo')).not.toBeNull();
    expect(brand().querySelector('.sidebar-company')).toBeNull();
  });

  it('affiche le nom de l’entreprise sous le logo, avec le nom complet en infobulle', () => {
    companyName.set('Atelier de mécanique Dupont & Fils');
    fixture.detectChanges();

    const name = brand().querySelector<HTMLElement>('.sidebar-company')!;
    expect(name.textContent?.trim()).toBe('Atelier de mécanique Dupont & Fils');
    expect(name.title).toBe('Atelier de mécanique Dupont & Fils');
    // Le logo continue de désigner le logiciel.
    expect(brand().querySelector('app-logo')!.textContent).toContain('Prévistock');
  });
});
