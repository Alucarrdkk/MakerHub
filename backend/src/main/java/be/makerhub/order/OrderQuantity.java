package be.makerhub.order;

/**
 * Résultat de OrderQuantityCalculator, avec les étapes intermédiaires du calcul pour pouvoir
 * l'expliquer (justification de la ligne proposée).
 *
 * @param coverageNeed consommation moyenne × (délai fournisseur + couverture), valeur exacte
 * @param need         besoin avant arrondi (peut être négatif : stock suffisant)
 * @param quantity     quantité à commander, multiple du conditionnement ; 0 si rien à commander
 */
public record OrderQuantity(double coverageNeed, double need, int quantity) {

    public boolean isNeeded() {
        return quantity > 0;
    }
}
