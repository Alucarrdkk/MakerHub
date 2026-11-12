import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Router } from '@angular/router';

import { AuthService } from '../../core/auth/auth.service';
import { Logo } from '../../shared/components/logo/logo';
import { getErrorMessage } from '../../shared/models/api-error';

/** Points clés présentés sur le volet d'identité de la page de connexion. */
const KEY_POINTS = [
  {
    icon: 'inventory_2',
    title: 'Un stock toujours juste',
    text: 'Chaque entrée et chaque sortie est tracée, avec son auteur et son motif.',
  },
  {
    icon: 'trending_down',
    title: 'Les ruptures anticipées',
    text: 'Date de rupture estimée et quantités à commander, chiffrées et expliquées.',
  },
  {
    icon: 'local_shipping',
    title: 'Des commandes suivies',
    text: 'Bons de commande, réceptions partielles et retards de livraison au même endroit.',
  },
];

/** Page de connexion : seule page accessible sans être connecté. */
@Component({
  selector: 'app-login',
  imports: [
    ReactiveFormsModule,
    Logo,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
  ],
  templateUrl: './login.html',
  styleUrl: './login.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class Login {
  private readonly authService = inject(AuthService);
  private readonly router = inject(Router);

  readonly keyPoints = KEY_POINTS;

  readonly form = inject(NonNullableFormBuilder).group({
    username: ['', Validators.required],
    password: ['', Validators.required],
  });

  readonly loading = signal(false);
  readonly errorMessage = signal<string | null>(null);
  readonly passwordVisible = signal(false);

  submit(): void {
    // Formulaire invalide : mat-error affiche déjà les messages (le formulaire est marqué « soumis »).
    if (this.form.invalid) {
      return;
    }
    this.loading.set(true);
    this.errorMessage.set(null);
    this.authService.login(this.form.getRawValue()).subscribe({
      next: () => this.router.navigate(['/']),
      error: (error: unknown) => {
        this.errorMessage.set(getErrorMessage(error));
        this.loading.set(false);
      },
    });
  }

  togglePasswordVisibility(): void {
    this.passwordVisible.update((visible) => !visible);
  }
}
