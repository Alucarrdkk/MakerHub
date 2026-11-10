package be.makerhub.common;

/**
 * Nettoyage des textes saisis, partagé par les services pour appliquer partout la même règle.
 */
public final class TextNormalizer {

    private TextNormalizer() {
    }

    /**
     * Champ facultatif : retire les espaces autour ; une saisie vide ou faite d'espaces devient null,
     * pour qu'en base « non renseigné » s'écrive toujours de la même façon.
     */
    public static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
