package be.makerhub.product;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Optional;

/**
 * Taux de TVA belges qu'un produit peut porter. Une énumération plutôt qu'un nombre libre : un taux qui
 * n'existe pas (19 %, 20 %…) ne peut pas entrer dans l'application. La base le vérifie aussi (CHECK, migration V12).
 *
 * En base et dans l'API, le taux voyage sous forme de pourcentage entier (21) ; le taux décimal (0.21) ne sert
 * qu'au calcul de la TVA (IndicativeVat).
 */
public enum VatRate {

    STANDARD(21),
    INTERMEDIATE(12),
    REDUCED(6),
    ZERO(0);

    private final int percent;

    VatRate(int percent) {
        this.percent = percent;
    }

    /** Pourcentage entier, tel qu'il est stocké et échangé avec le frontend : 21. */
    public int percent() {
        return percent;
    }

    /** Taux décimal utilisé dans les calculs : 0.21 (BigDecimal pour éviter les erreurs d'arrondi d'un double). */
    public BigDecimal rate() {
        return BigDecimal.valueOf(percent, 2);
    }

    /** Libellé imprimé sur le bon : « 21 % » (espace avant le signe, usage français). */
    public String label() {
        return percent + " %";
    }

    /** Taux correspondant à un pourcentage ; vide si ce pourcentage n'est pas un taux belge. */
    public static Optional<VatRate> fromPercent(int percent) {
        return Arrays.stream(values())
                .filter(rate -> rate.percent == percent)
                .findFirst();
    }

    /**
     * Même conversion, pour une valeur déjà contrôlée (Bean Validation, contrainte de la base) :
     * un pourcentage inconnu ici est une erreur de programmation.
     */
    public static VatRate ofPercent(int percent) {
        return fromPercent(percent)
                .orElseThrow(() -> new IllegalArgumentException("Taux de TVA inconnu : " + percent));
    }
}
