package be.makerhub.supplier;

import be.makerhub.supplier.dto.SupplierResponse;

/**
 * Conversion entité → DTO, écrite à la main pour rester simple à lire.
 */
public final class SupplierMapper {

    private SupplierMapper() {
    }

    public static SupplierResponse toResponse(Supplier supplier) {
        return new SupplierResponse(
                supplier.getId(),
                supplier.getName(),
                supplier.getEmail(),
                supplier.getPhone(),
                supplier.getLeadTimeDays());
    }
}
