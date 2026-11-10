package be.makerhub.user.dto;

/**
 * Messages de validation partagés par les DTO de création et de modification d'un compte,
 * pour ne pas les écrire deux fois.
 */
final class UserValidationMessages {

    static final String PASSWORD_TOO_LONG =
            "Le mot de passe est trop long (72 octets maximum, un caractère accentué compte pour 2)";

    private UserValidationMessages() {
    }
}
