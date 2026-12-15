package be.makerhub.company;

import java.util.ArrayList;
import java.util.List;

/**
 * Nom et coordonnées de l'entreprise cliente, copie immuable de la fiche lue par le PDF des bons de commande et
 * par les consignes de l'assistant IA. Seul le nom est toujours présent ; une coordonnée non renseignée vaut null.
 */
public record CompanyIdentity(
        String name,
        String addressLine,
        String postalCode,
        String city,
        String country,
        String vatNumber,
        String email,
        String phone) {

    /**
     * Adresse postale prête à imprimer, une ligne par élément renseigné : « Rue de l'Atelier 12 »,
     * « 1000 Bruxelles », « Belgique ». Un élément absent ne laisse ni ligne vide ni espace en trop.
     */
    public List<String> addressLines() {
        List<String> lines = new ArrayList<>();
        addIfPresent(lines, addressLine);
        addIfPresent(lines, String.join(" ", presentValues(postalCode, city)));
        addIfPresent(lines, country);
        return List.copyOf(lines);
    }

    private static List<String> presentValues(String... values) {
        List<String> present = new ArrayList<>();
        for (String value : values) {
            addIfPresent(present, value);
        }
        return present;
    }

    private static void addIfPresent(List<String> lines, String value) {
        if (value != null && !value.isBlank()) {
            lines.add(value);
        }
    }
}
