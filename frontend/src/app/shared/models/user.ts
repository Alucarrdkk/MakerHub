/**
 * Modèles liés aux utilisateurs, calqués exactement sur les DTO renvoyés par l'API.
 */

/** Les deux rôles gérés par l'application (mêmes valeurs que l'énumération du backend). */
export type Role = 'MAGASINIER' | 'RESPONSABLE';

/** Libellés français des rôles, utilisés partout où un rôle est affiché. */
export const ROLE_LABELS: Record<Role, string> = {
  MAGASINIER: 'Magasinier',
  RESPONSABLE: 'Responsable',
};

export interface User {
  id: number;
  username: string;
  fullName: string;
  role: Role;
}

/** Corps de POST /api/users. */
export interface CreateUserRequest {
  username: string;
  password: string;
  fullName: string;
  role: Role;
}

/** Corps de PUT /api/users/{id} : un mot de passe null signifie « inchangé ». */
export interface UpdateUserRequest {
  fullName: string;
  role: Role;
  password: string | null;
}
