/**
 * Modèles échangés avec l'API d'authentification (/api/auth).
 */
import { User } from './user';

/** Corps de POST /api/auth/login. */
export interface LoginRequest {
  username: string;
  password: string;
}

/** Réponse de la connexion : le jeton JWT et l'utilisateur connecté. */
export interface LoginResponse {
  token: string;
  user: User;
}
