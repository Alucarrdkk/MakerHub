import { ChangeDetectionStrategy, Component, inject } from '@angular/core';

import { AuthService } from '../../core/auth/auth.service';

/**
 * Page d'accueil provisoire après connexion.
 * Le vrai tableau de bord (indicateurs, alertes, ruptures prévues) sera construit à l'étape 7.
 */
@Component({
  selector: 'app-dashboard',
  templateUrl: './dashboard.html',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Dashboard {
  readonly user = inject(AuthService).currentUser;
}
