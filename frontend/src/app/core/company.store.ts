import { computed, effect, inject, Injectable, signal, untracked } from '@angular/core';
import { Subscription } from 'rxjs';

import { CompanyService } from './company.service';
import { AuthService } from './auth/auth.service';

/**
 * Nom de l'entreprise cliente, partagé par la barre latérale (sous le logo Prévistock) et la page Paramètres.
 *
 * Il suit la session : chargé dès qu'un utilisateur est connecté, vidé à la déconnexion (le compte suivant
 * ne doit pas voir, même un instant, le nom lu par le précédent). Après un enregistrement de la fiche, la page
 * Paramètres le met à jour ici : la barre latérale suit sans nouvelle requête.
 * Un échec de lecture n'est pas bloquant : le nom est purement informatif, rien ne s'affiche sous le logo.
 */
@Injectable({ providedIn: 'root' })
export class CompanyStore {
  private readonly companyService = inject(CompanyService);
  private readonly authService = inject(AuthService);

  private readonly name = signal<string | null>(null);
  /** Nom de l'entreprise ; null tant qu'il n'est pas chargé (ou si sa lecture a échoué). */
  readonly companyName = this.name.asReadonly();

  /**
   * Seul l'identifiant compte : relire son propre compte (nom modifié) redonne un nouvel objet utilisateur,
   * mais le même identifiant, et ne doit pas relancer de requête. Un computed ne notifie que si la valeur change.
   */
  private readonly userId = computed(() => this.authService.currentUser()?.id ?? null);
  /** Lecture en cours : annulée si la session change avant la réponse (réponse devenue sans objet). */
  private loading?: Subscription;

  constructor() {
    effect(() => {
      const userId = this.userId();
      // untracked : le chargement écrit un signal, qui ne doit pas devenir une dépendance de l'effet.
      untracked(() => (userId === null ? this.clear() : this.load()));
    });
  }

  /** Appelé après un enregistrement réussi de la fiche : le nouveau nom s'affiche aussitôt. */
  setName(name: string): void {
    this.name.set(name);
  }

  private load(): void {
    this.loading?.unsubscribe();
    this.loading = this.companyService.get().subscribe({
      next: (company) => this.name.set(company.name),
      error: () => this.name.set(null),
    });
  }

  private clear(): void {
    this.loading?.unsubscribe();
    this.name.set(null);
  }
}
