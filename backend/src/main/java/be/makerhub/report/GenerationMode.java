package be.makerhub.report;

/** Origine d'un rapport hebdomadaire (mêmes valeurs que le CHECK de la migration V7). */
public enum GenerationMode {

    /** Tâche planifiée du lundi matin : pas d'auteur. */
    SCHEDULED,

    /** Bouton « Générer » d'un utilisateur, qui en est l'auteur. */
    MANUAL
}
