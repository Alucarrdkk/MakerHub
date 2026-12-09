package be.makerhub.company;

import static be.makerhub.common.TextNormalizer.blankToNull;

import be.makerhub.company.dto.CompanyProfileRequest;
import be.makerhub.company.dto.CompanyProfileResponse;

/**
 * Conversion entité ↔ DTO, écrite à la main pour rester simple à lire.
 * La réponse lit l'auteur de la dernière modification : à appeler dans une transaction.
 */
public final class CompanyProfileMapper {

    private CompanyProfileMapper() {
    }

    public static CompanyProfileResponse toResponse(CompanyProfile profile) {
        return new CompanyProfileResponse(
                profile.getName(),
                profile.getAddressLine(),
                profile.getPostalCode(),
                profile.getCity(),
                profile.getCountry(),
                profile.getVatNumber(),
                profile.getEmail(),
                profile.getPhone(),
                CompanyProfile.PLACEHOLDER_NAME.equals(profile.getName()),
                profile.getUpdatedAt(),
                profile.getUpdatedBy() == null ? null : profile.getUpdatedBy().getFullName());
    }

    /**
     * Requête déjà validée (@Valid) : le nom n'est pas vide. Textes débarrassés des espaces autour ; une coordonnée
     * vide devient null, pour qu'en base « non renseigné » s'écrive toujours de la même façon (et que le PDF
     * n'imprime jamais une ligne vide).
     */
    public static CompanyIdentity toIdentity(CompanyProfileRequest request) {
        return new CompanyIdentity(
                request.name().strip(),
                blankToNull(request.addressLine()),
                blankToNull(request.postalCode()),
                blankToNull(request.city()),
                blankToNull(request.country()),
                blankToNull(request.vatNumber()),
                blankToNull(request.email()),
                blankToNull(request.phone()));
    }
}
