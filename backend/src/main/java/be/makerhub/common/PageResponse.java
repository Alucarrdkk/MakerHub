package be.makerhub.common;

import java.util.List;

import org.springframework.data.domain.Page;

/**
 * Page de résultats renvoyée par l'API. On n'expose pas directement l'objet Page de Spring Data :
 * son format JSON est interne au framework et peut changer d'une version à l'autre.
 *
 * @param content       éléments de la page
 * @param page          numéro de la page (la première vaut 0)
 * @param size          taille de page demandée
 * @param totalElements nombre total d'éléments, toutes pages confondues
 * @param totalPages    nombre total de pages
 */
public record PageResponse<T>(List<T> content, int page, int size, long totalElements, int totalPages) {

    /** Construit la réponse à partir d'une page Spring Data dont les éléments sont déjà convertis en DTO. */
    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages());
    }
}
