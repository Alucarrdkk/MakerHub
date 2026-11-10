package be.makerhub.forecast;

import be.makerhub.product.Product;

/**
 * Un produit et sa prévision BRUTE (valeurs exactes, non arrondies).
 * Destiné aux calculs des autres fonctionnalités (ex. quantité proposée d'un bon de commande),
 * qui ne doivent pas travailler sur les valeurs arrondies pour l'affichage.
 * Le fournisseur du produit est déjà chargé : il peut être lu même hors transaction.
 */
public record ProductForecast(Product product, Forecast forecast) {
}
