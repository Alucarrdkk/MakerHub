package be.makerhub.ai;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.user.Role;

/**
 * Ce qui se passe pendant UNE question à l'assistant, collecté par les outils : qui pose la question (et son rôle),
 * quelles données ont été consultées, quels brouillons ont été préparés.
 *
 * Il est transmis aux outils par le toolContext de Spring AI, que le modèle ne voit pas : le modèle ne peut
 * donc ni changer l'utilisateur, ni inventer un lien vers un brouillon (la réponse affiche les brouillons
 * enregistrés ici, pas ceux que citerait le texte du modèle).
 *
 * Méthodes synchronisées : la question s'exécute sur un autre thread que la requête HTTP (échéance globale),
 * cela garantit que la requête lit bien ce que les outils ont écrit.
 */
public class AssistantTurn {

    /** Clé de l'AssistantTurn dans le toolContext. */
    public static final String CONTEXT_KEY = "assistantTurn";

    private final String username;
    private final Role role;
    // LinkedHashSet : chaque source une seule fois, dans l'ordre de la première consultation
    private final Set<String> sources = new LinkedHashSet<>();
    private final List<PurchaseOrderSummary> draftOrders = new ArrayList<>();

    public AssistantTurn(String username, Role role) {
        this.username = username;
        this.role = role;
    }

    /** Utilisateur connecté, auteur d'un brouillon préparé par l'assistant. */
    public String username() {
        return username;
    }

    /** Rôle de l'utilisateur connecté : les compteurs lus par les outils (notifications non lues) en dépendent. */
    public Role role() {
        return role;
    }

    public synchronized void addSource(String label) {
        sources.add(label);
    }

    /** Un même brouillon complété deux fois pendant la question n'apparaît qu'une fois (le plus récent). */
    public synchronized void addDraftOrder(PurchaseOrderSummary order) {
        draftOrders.removeIf(existing -> existing.id().equals(order.id()));
        draftOrders.add(order);
    }

    public synchronized List<String> sources() {
        return List.copyOf(sources);
    }

    public synchronized List<PurchaseOrderSummary> draftOrders() {
        return List.copyOf(draftOrders);
    }
}
