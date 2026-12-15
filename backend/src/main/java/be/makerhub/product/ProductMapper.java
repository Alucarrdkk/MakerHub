package be.makerhub.product;

import be.makerhub.product.dto.ProductResponse;

/**
 * Conversion entité → DTO, écrite à la main pour rester simple à lire.
 * Lit le nom du fournisseur : l'appelant doit donc être dans une transaction, ou avoir chargé
 * le fournisseur avec le produit (@EntityGraph).
 */
public final class ProductMapper {

    private ProductMapper() {
    }

    public static ProductResponse toResponse(Product product) {
        return new ProductResponse(
                product.getId(),
                product.getSku(),
                product.getName(),
                product.getUnit(),
                product.getCurrentStock(),
                product.getMinThreshold(),
                product.getPackSize(),
                product.getUnitPrice(),
                product.getVatRate().percent(),
                product.getLeadTimeDays(),
                product.getSupplier().getId(),
                product.getSupplier().getName(),
                product.isBelowThreshold());
    }
}
