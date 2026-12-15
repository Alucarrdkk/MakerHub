package be.makerhub.ai;

/** Fonctionnalité à l'origine d'un appel à l'IA : elle indique au responsable d'où vient la dépense. */
public enum AiFeature {

    /** Question posée à l'assistant. */
    ASSISTANT,

    /** Rédaction du rapport hebdomadaire, planifiée ou demandée par un utilisateur. */
    WEEKLY_REPORT
}
