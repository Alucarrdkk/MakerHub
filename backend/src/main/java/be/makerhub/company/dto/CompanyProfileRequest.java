package be.makerhub.company.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Nouvelle fiche de l'entreprise (la page envoie le formulaire complet). Mêmes longueurs que les colonnes de la
 * migration V11 : une valeur refusée ici l'aurait été par la base, mais avec un message clair par champ (400).
 * Seul le nom est obligatoire ; une coordonnée vide (ou faite d'espaces) est acceptée et enregistrée comme null
 * par le service (@Email laisse passer "").
 */
public record CompanyProfileRequest(
        @NotBlank(message = "Le nom de l'entreprise est obligatoire")
        @Size(max = 120, message = "Le nom de l'entreprise ne peut pas dépasser 120 caractères")
        // Pas de caractère de contrôle (retour à la ligne…) : le nom est imprimé sur le PDF, journalisé et donné à l'IA
        @Pattern(regexp = "[^\\p{Cc}]*", message = "Le nom de l'entreprise ne peut pas contenir de retour à la ligne")
        String name,

        @Size(max = 200, message = "L'adresse ne peut pas dépasser 200 caractères")
        String addressLine,

        @Size(max = 20, message = "Le code postal ne peut pas dépasser 20 caractères")
        String postalCode,

        @Size(max = 100, message = "La localité ne peut pas dépasser 100 caractères")
        String city,

        @Size(max = 100, message = "Le pays ne peut pas dépasser 100 caractères")
        String country,

        @Size(max = 30, message = "Le numéro de TVA ne peut pas dépasser 30 caractères")
        String vatNumber,

        @Email(message = "L'adresse e-mail n'est pas valide")
        @Size(max = 254, message = "L'adresse e-mail ne peut pas dépasser 254 caractères")
        String email,

        @Size(max = 30, message = "Le téléphone ne peut pas dépasser 30 caractères")
        String phone) {
}
