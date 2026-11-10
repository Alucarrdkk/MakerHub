package be.makerhub.order.dto;

import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Livraison reçue pour un bon de commande : une entrée par ligne livrée. Une ligne non mentionnée n'a rien reçu.
 * @Valid sur la liste : chaque élément est validé aussi (erreurs nommées ex. « lines[0].quantity »).
 */
public record ReceptionRequest(
        @NotEmpty(message = "Indiquez au moins une ligne reçue")
        List<@NotNull(message = "La ligne reçue est obligatoire") @Valid ReceptionLineRequest> lines) {
}
