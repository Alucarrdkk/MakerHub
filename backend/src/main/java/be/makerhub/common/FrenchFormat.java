package be.makerhub.common;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;

/**
 * Mise en forme des nombres, montants et dates au format français (« 1 234,5 », « 12,50 € », « 10/11/2026 »),
 * pour les textes produits par le serveur : justifications des propositions, bons de commande en PDF, valeurs
 * déjà rédigées du rapport hebdomadaire (quantités avec leur unité accordée).
 *
 * Le séparateur des milliers est une espace insécable classique (U+00A0) et non l'espace fine (U+202F)
 * que Java utilise par défaut en français : l'espace fine n'existe pas dans l'encodage des polices
 * standard du PDF (WinAnsi), elle s'afficherait comme un caractère manquant.
 */
public final class FrenchFormat {

    private static final char NO_BREAK_SPACE = '\u00A0';
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    /** Symboles d'unités, toujours invariables (comparés en minuscules : « L » comme « l »). */
    private static final Set<String> INVARIABLE_SYMBOLS = Set.of(
            "mg", "g", "kg", "t", "mm", "cm", "dm", "m", "km", "ml", "cl", "dl", "l", "m2", "m²", "m3", "m³");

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

    /**
     * Quantité suivie de son unité accordée : « 1 pièce », « 100 pièces », « 6 litres », « 2,5 kg ».
     * Sert aux textes rédigés par l'IA (rapport hebdomadaire) : le modèle recopie ces libellés au lieu de devoir
     * accorder lui-même les unités, ce qu'il fait mal. Nombre au format français, au plus deux décimales.
     *
     * Règle d'accord (volontairement simple, pour les unités d'un atelier) :
     * - pluriel seulement si la quantité est SUPÉRIEURE à 1 : « 0 pièce », « 1 pièce », mais « 1,5 pièces » ;
     * - unités invariables : les symboles (kg, g, m, L, mm…, voir INVARIABLE_SYMBOLS) et les mots qui se terminent
     *   déjà par s, x ou z (« 3 colis ») ;
     * - mots en « au » / « eau » : pluriel en x (« 2 rouleaux », « 3 tuyaux ») ; sinon pluriel en s ;
     * - unité de plusieurs mots (« boîte de 100 ») : seul le premier mot s'accorde (« 2 boîtes de 100 »).
     */
    public static String quantity(double value, String unit) {
        return decimal(value, 2) + " " + (value > 1 ? plural(unit) : unit);
    }

    private static String plural(String unit) {
        String trimmed = unit.strip();
        int space = trimmed.indexOf(' ');
        String firstWord = space < 0 ? trimmed : trimmed.substring(0, space);
        String rest = space < 0 ? "" : trimmed.substring(space);
        return pluralWord(firstWord) + rest;
    }

    private static String pluralWord(String word) {
        String lower = word.toLowerCase(Locale.ROOT);
        if (word.isEmpty() || INVARIABLE_SYMBOLS.contains(lower)
                || lower.endsWith("s") || lower.endsWith("x") || lower.endsWith("z")) {
            return word;
        }
        return lower.endsWith("au") ? word + "x" : word + "s";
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
