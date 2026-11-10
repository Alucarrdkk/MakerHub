package be.makerhub.supplier.dto;

/**
 * Fournisseur tel qu'il est renvoyé par l'API.
 */
public record SupplierResponse(Long id, String name, String email, String phone, int leadTimeDays) {
}
