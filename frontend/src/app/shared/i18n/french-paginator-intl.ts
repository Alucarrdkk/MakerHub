import { Injectable } from '@angular/core';
import { MatPaginatorIntl } from '@angular/material/paginator';

/**
 * Libellés français de mat-paginator (par défaut en anglais : « Items per page », « 1 – 20 of 135 »).
 * Fourni une seule fois dans app.config.ts : tous les paginateurs de l'application en profitent.
 */
@Injectable()
export class FrenchPaginatorIntl extends MatPaginatorIntl {
  override itemsPerPageLabel = 'Éléments par page :';
  override nextPageLabel = 'Page suivante';
  override previousPageLabel = 'Page précédente';
  override firstPageLabel = 'Première page';
  override lastPageLabel = 'Dernière page';

  /** Ex. « 21 – 40 sur 135 » ; `page` commence à 0, comme dans mat-paginator. */
  override getRangeLabel = (page: number, pageSize: number, length: number): string => {
    if (length === 0) {
      return '0 sur 0';
    }
    const start = page * pageSize;
    // La dernière page peut être incomplète : on ne dépasse pas le nombre total d'éléments.
    const end = Math.min(start + pageSize, length);
    return `${start + 1} – ${end} sur ${length}`;
  };
}
