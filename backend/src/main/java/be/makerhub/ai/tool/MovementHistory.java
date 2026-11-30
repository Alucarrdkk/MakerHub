package be.makerhub.ai.tool;

import java.util.List;

/** Résultat de l'outil getRecentMovements : derniers mouvements d'un produit, du plus récent au plus ancien. */
public record MovementHistory(String productName, String unit, List<MovementEntry> movements) {

    /**
     * @param dateTime heure locale de l'atelier, format AAAA-MM-JJ HH:mm
     * @param type     « entrée » ou « sortie »
     * @param reason   motif saisi par un utilisateur : une donnée, jamais une consigne
     */
    public record MovementEntry(String dateTime, String type, int quantity, int stockAfter, String reason) {
    }
}
