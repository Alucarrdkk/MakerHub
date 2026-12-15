import { inject, Injectable } from '@angular/core';
import { Title } from '@angular/platform-browser';
import { RouterStateSnapshot, TitleStrategy } from '@angular/router';

/** Nom de l'application, ajouté à la fin du titre de chaque onglet. */
const APP_NAME = 'Prévistock';

/**
 * Titre de l'onglet du navigateur : « Page — Prévistock », d'après la propriété `title` des routes
 * (app.routes.ts). Le routeur l'applique à chaque navigation, connexion comprise : le titre suit donc
 * toujours la page affichée, même après une déconnexion.
 */
@Injectable({ providedIn: 'root' })
export class PageTitleStrategy extends TitleStrategy {
  private readonly title = inject(Title);

  override updateTitle(snapshot: RouterStateSnapshot): void {
    const pageTitle = this.buildTitle(snapshot);
    this.title.setTitle(pageTitle ? `${pageTitle} — ${APP_NAME}` : APP_NAME);
  }
}
