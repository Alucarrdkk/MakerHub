package be.makerhub.order;

/**
 * Résultat de OrderQuantityCalculator, avec les étapes intermédiaires du calcul pour pouvoir
 * l'expliquer (justification de la ligne proposée).
 *
 * @param coverageDays couverture utilisée pour ce calcul, en jours : la justification cite ainsi la valeur
 *                     réellement appliquée, même si le paramètre change ensuite
 * @param coverageNeed consommation moyenne × (délai de livraison du produit + couverture), valeur exacte
 * @param need         besoin avant arrondi (peut être négatif : stock suffisant)
 * @param quantity     quantité à commander, multiple du conditionnement ; 0 si rien à commander
 */
public record OrderQuantity(int coverageDays, double coverageNeed, double need, int quantity) {

    public boolean isNeeded() {
        return quantity > 0;
    }
}
