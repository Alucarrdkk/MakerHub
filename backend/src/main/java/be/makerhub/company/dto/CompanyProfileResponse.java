package be.makerhub.company.dto;

import java.time.Instant;

/**
 * Fiche de l'entreprise telle qu'elle est renvoyée par l'API. Une coordonnée non renseignée vaut null.
 *
 * @param needsSetup    true tant que le nom est encore le nom provisoire de la migration (« Mon entreprise ») :
 *                      l'interface invite alors le responsable à compléter la fiche
 * @param updatedAt     dernière modification ; null si la fiche d'origine n'a jamais été modifiée
 * @param updatedByName nom complet de l'auteur de la dernière modification ; null si jamais modifiée
 *                      ou si son compte a été supprimé
 */
public record CompanyProfileResponse(
        String name,
        String addressLine,
        String postalCode,
        String city,
        String country,
        String vatNumber,
        String email,
        String phone,
        boolean needsSetup,
        Instant updatedAt,
        String updatedByName) {
}
