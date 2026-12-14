import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { CompanyStore } from '../../core/company.store';
import { Logo } from '../../shared/components/logo/logo';

/**
 * En-tête de la barre latérale : le logo Prévistock (le logiciel) et, dessous, le nom de l'entreprise
 * cliente qui l'utilise. Le nom vient de CompanyStore, chargé dès la connexion ; tant qu'il n'est pas
 * connu (ou si sa lecture a échoué), seul le logo s'affiche.
 */
@Component({
  selector: 'app-sidebar-brand',
  imports: [Logo],
  templateUrl: './sidebar-brand.html',
  styleUrl: './sidebar-brand.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SidebarBrand {
  readonly companyName = inject(CompanyStore).companyName;
}
