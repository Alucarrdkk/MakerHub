package be.makerhub.order;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.ReceptionLineRequest;
import be.makerhub.stock.MovementType;
import be.makerhub.stock.StockMovementService;

/**
 * Réception des livraisons fournisseurs (y compris partielles) et solde des bons dont le reste n'arrivera pas.
 *
 * Les règles (statut réceptionnable, ligne du bon, reste à recevoir, nouveau statut) sont portées par
 * l'entité PurchaseOrder ; le stock est modifié uniquement par StockMovementService. Ce service enchaîne
 * les deux dans UNE transaction : lignes, statut et mouvements de stock sont enregistrés ensemble, ou rien.
 * Pas de table dédiée : l'historique d'une réception, ce sont ses mouvements d'entrée (motif, auteur, date).
 */
@Service
@Transactional(readOnly = true)
public class ReceptionService {

    private final PurchaseOrderService purchaseOrderService;
    private final StockMovementService stockMovementService;
    private final Clock clock;

    public ReceptionService(PurchaseOrderService purchaseOrderService, StockMovementService stockMovementService,
                            Clock clock) {
        this.purchaseOrderService = purchaseOrderService;
        this.stockMovementService = stockMovementService;
        this.clock = clock;
    }

    /**
     * Enregistre une livraison : pour chaque ligne livrée, la quantité reçue augmente et une entrée de stock
     * est créée (motif « Réception du bon BC-AAAA-NNNN », auteur = utilisateur connecté).
     * Refusé (409) si le bon n'attend pas de livraison, si une ligne figure deux fois ou si une quantité dépasse
     * le reste à recevoir ; 404 si une ligne n'appartient pas au bon. Dans tous ces cas, rien n'est enregistré.
     *
     * @param receivedLines quantités livrées maintenant (une ligne non mentionnée n'a rien reçu)
     * @param username      utilisateur connecté, auteur des mouvements de stock
     */
    @Transactional
    public PurchaseOrderDetail receive(Long orderId, List<ReceptionLineRequest> receivedLines, String username) {
        Map<Long, Integer> quantitiesByLineId = quantitiesByLineId(receivedLines);
        // Verrou du bon : deux réceptions simultanées du même bon s'exécutent l'une après l'autre,
        // la seconde voit donc les quantités déjà reçues par la première
        PurchaseOrder order = purchaseOrderService.getOrderForUpdate(orderId);
        order.receive(quantitiesByLineId);

        recordStockEntries(order, quantitiesByLineId, username);
        return toDetail(order);
    }

    /**
     * Une entrée de stock par ligne reçue. Chaque mouvement verrouille la ligne de son produit jusqu'à la fin
     * de la transaction : les entrées sont donc créées triées par id de produit. Ordre fixe des verrous produit
     * → pas d'interblocage entre deux réceptions simultanées de bons différents contenant les mêmes produits.
     */
    private void recordStockEntries(PurchaseOrder order, Map<Long, Integer> quantitiesByLineId, String username) {
        String reason = "Réception du bon " + order.getReference();
        quantitiesByLineId.keySet().stream()
                .map(order::getLine)
                .sorted(Comparator.comparing(line -> line.getProduct().getId()))
                .forEach(line -> stockMovementService.recordMovement(line.getProduct().getId(), MovementType.IN,
                        quantitiesByLineId.get(line.getId()), reason, username));
    }

    /** Solde un bon partiellement reçu dont le reste ne sera jamais livré (409 pour tout autre statut). */
    @Transactional
    public PurchaseOrderDetail close(Long orderId) {
        PurchaseOrder order = purchaseOrderService.getOrderForUpdate(orderId);
        order.close();
        return toDetail(order);
    }

    /**
     * Quantité reçue par ligne (LinkedHashMap : les contrôles suivent l'ordre de la demande, et donc le
     * premier message d'erreur renvoyé concerne la première ligne fautive). Une ligne indiquée deux fois est
     * refusée plutôt qu'additionnée : c'est presque toujours une erreur de saisie.
     */
    private static Map<Long, Integer> quantitiesByLineId(List<ReceptionLineRequest> receivedLines) {
        Map<Long, Integer> quantitiesByLineId = new LinkedHashMap<>();
        for (ReceptionLineRequest receivedLine : receivedLines) {
            if (quantitiesByLineId.putIfAbsent(receivedLine.lineId(), receivedLine.quantity()) != null) {
                throw new BusinessRuleException("La ligne (id " + receivedLine.lineId()
                        + ") figure plusieurs fois dans la réception : indiquez sa quantité une seule fois");
            }
        }
        return quantitiesByLineId;
    }

    private PurchaseOrderDetail toDetail(PurchaseOrder order) {
        return PurchaseOrderMapper.toDetail(order, LocalDate.now(clock));
    }
}
