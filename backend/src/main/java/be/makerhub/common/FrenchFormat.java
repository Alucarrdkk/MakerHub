package be.makerhub.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Mise en forme des nombres, montants et dates au format français (« 1 234,5 », « 12,50 € », « 10/11/2026 »),
 * pour les textes produits par le serveur : justifications des propositions, bons de commande en PDF.
 *
 * Le séparateur des milliers est une espace insécable classique (U+00A0) et non l'espace fine (U+202F)
 * que Java utilise par défaut en français : l'espace fine n'existe pas dans l'encodage des polices
 * standard du PDF (WinAnsi), elle s'afficherait comme un caractère manquant.
 */
public final class FrenchFormat {

    private static final char NO_BREAK_SPACE = '\u00A0';
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private FrenchFormat() {
    }

    /** Nombre avec au plus {@code maxDecimals} décimales, arrondi au plus proche (0,4666 → « 0,47 »), sans zéros inutiles. */
    public static String decimal(double value, int maxDecimals) {
        DecimalFormat format = new DecimalFormat("#,##0" + (maxDecimals > 0 ? "." + "#".repeat(maxDecimals) : ""),
                symbols());
        format.setRoundingMode(RoundingMode.HALF_UP);
        // BigDecimal.valueOf : arrondit la valeur décimale affichée par Java, pas sa représentation binaire
        return format.format(BigDecimal.valueOf(value));
    }

    /** Montant en euros, toujours avec deux décimales : « 1 234,50 € ». */
    public static String amount(BigDecimal value) {
        DecimalFormat format = new DecimalFormat("#,##0.00", symbols());
        format.setRoundingMode(RoundingMode.HALF_UP);
        return format.format(value) + NO_BREAK_SPACE + "€";
    }

    /** Date au format jour/mois/année : « 10/11/2026 ». */
    public static String date(LocalDate date) {
        return DATE.format(date);
    }

    private static DecimalFormatSymbols symbols() {
        DecimalFormatSymbols symbols = DecimalFormatSymbols.getInstance(Locale.FRANCE);
        symbols.setGroupingSeparator(NO_BREAK_SPACE);
        return symbols;
    }
}
