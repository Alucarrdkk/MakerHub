package be.makerhub.order;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.common.PageResponse;
import be.makerhub.order.dto.AddLineRequest;
import be.makerhub.order.dto.CreatePurchaseOrderRequest;
import be.makerhub.order.dto.ProposalResponse;
import be.makerhub.order.dto.PurchaseOrderDetail;
import be.makerhub.order.dto.PurchaseOrderSummary;
import be.makerhub.order.dto.ReceptionRequest;
import be.makerhub.order.dto.RejectPurchaseOrderRequest;
import be.makerhub.order.dto.UpdateLineRequest;

/**
 * Bons de commande fournisseurs, accessibles à tout utilisateur connecté (magasinier et responsable).
 * Exceptions, vérifiées par SecurityConfig : approuver, refuser et annuler sont réservés au responsable.
 * La validation au-delà du seuil d'approbation est refusée au magasinier par l'entité PurchaseOrder (403).
 */
@Tag(name = "Bons de commande", description = """
        Propositions automatiques, brouillons modifiables, validation, annulation, réception, solde et export PDF. \
        Quantité proposée = consommation moyenne/jour × (délai de livraison du produit + couverture) \
        + seuil minimum − stock actuel − quantité déjà en commande (bons validés ou partiellement reçus), \
        arrondie au multiple supérieur du conditionnement ; aucune proposition si le résultat est <= 0. \
        Couverture (coverageDays) et seuil d'approbation (approvalThreshold) : réglables par le responsable \
        (page Paramètres), valeurs en vigueur dans /api/settings. \
        Statuts : DRAFT (seul modifiable / supprimable) → VALIDATED → (PARTIALLY_RECEIVED →) RECEIVED par les \
        réceptions (une livraison complète fait passer directement de VALIDATED à RECEIVED) ; \
        VALIDATED → CANCELLED tant que rien n'a été reçu ; PARTIALLY_RECEIVED → CLOSED (soldé) quand le reste \
        ne sera jamais livré ; toute autre transition → 409. \
        Circuit d'approbation : au-delà du seuil d'approbation (montant total strictement supérieur, voir \
        approvalThreshold dans le détail), un magasinier ne valide pas lui-même (403) : il SOUMET le bon \
        (DRAFT → PENDING_APPROVAL, plus modifiable), qu'un responsable APPROUVE (→ VALIDATED) ou REFUSE avec un \
        motif (→ DRAFT). Tout utilisateur connecté (en pratique le magasinier) peut RETIRER la demande \
        (→ DRAFT). Un responsable valide directement un bon au-delà du seuil. Approuver, refuser et annuler sont réservés au responsable (403 pour un magasinier, \
        avant toute lecture du bon). Un bon à approuver n'est ni attendu, ni en retard, ni exportable en PDF.""")
@RestController
@RequestMapping("/api/purchase-orders")
public class PurchaseOrderController {

    private final PurchaseOrderService purchaseOrderService;
    private final OrderProposalService orderProposalService;
    private final PurchaseOrderPdfService purchaseOrderPdfService;
    private final ReceptionService receptionService;
    private final PurchaseOrderApprovalService purchaseOrderApprovalService;

    public PurchaseOrderController(PurchaseOrderService purchaseOrderService,
                                   OrderProposalService orderProposalService,
                                   PurchaseOrderPdfService purchaseOrderPdfService,
                                   ReceptionService receptionService,
                                   PurchaseOrderApprovalService purchaseOrderApprovalService) {
        this.purchaseOrderService = purchaseOrderService;
        this.orderProposalService = orderProposalService;
        this.purchaseOrderPdfService = purchaseOrderPdfService;
        this.receptionService = receptionService;
        this.purchaseOrderApprovalService = purchaseOrderApprovalService;
    }

    @Operation(summary = "Lister les bons de commande (les plus récents d'abord), avec filtres facultatifs et pagination",
            description = "Tri : date de création décroissante, puis identifiant décroissant (ordre stable entre les "
                    + "pages). Les filtres statut et recherche se combinent. Une page négative est ramenée à 0, "
                    + "une taille hors bornes entre 1 et 100. 400 si le statut est inconnu.")
    @GetMapping
    public PageResponse<PurchaseOrderSummary> search(
            @Parameter(description = "Ne garder que les bons de ce statut")
            @RequestParam(required = false) PurchaseOrderStatus status,
            @Parameter(description = "Texte cherché dans la référence du bon ou le nom du fournisseur "
                    + "(contient, sans tenir compte de la casse ; vide = pas de filtre)")
            @RequestParam(required = false) String search,
            @Parameter(description = "Numéro de page, à partir de 0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Nombre de bons par page (100 au maximum)")
            @RequestParam(defaultValue = "20") int size) {
        return purchaseOrderService.search(status, search, page, size);
    }

    @Operation(summary = "Consulter un bon de commande et ses lignes (triées par nom de produit)")
    @GetMapping("/{id}")
    public PurchaseOrderDetail findById(@PathVariable Long id) {
        return purchaseOrderService.findById(id);
    }

    @Operation(summary = "Générer les propositions de commande",
            description = "Produits dont la prévision n'est pas OK, regroupés par fournisseur dans le brouillon "
                    + "existant le plus récent ou dans un nouveau brouillon. Un produit déjà présent dans un "
                    + "brouillon ou un bon à approuver est ignoré : relancer la génération ne crée pas de doublon. Chaque ligne "
                    + "proposée porte sa justification chiffrée.")
    @PostMapping("/proposals")
    public ProposalResponse generateProposals(@AuthenticationPrincipal UserDetails currentUser) {
        return orderProposalService.generateProposals(currentUser.getUsername());
    }

    @Operation(summary = "Créer un bon de commande vide (brouillon) pour un fournisseur")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PurchaseOrderDetail create(@Valid @RequestBody CreatePurchaseOrderRequest request,
                                      @AuthenticationPrincipal UserDetails currentUser) {
        return purchaseOrderService.create(request.supplierId(), currentUser.getUsername());
    }

    @Operation(summary = "Ajouter un produit à un brouillon (au prix actuel du produit)",
            description = "409 si le bon n'est pas un brouillon, si le produit n'est pas fourni par le "
                    + "fournisseur du bon ou s'il figure déjà dans le bon.")
    @PostMapping("/{id}/lines")
    @ResponseStatus(HttpStatus.CREATED)
    public PurchaseOrderDetail addLine(@PathVariable Long id, @Valid @RequestBody AddLineRequest request) {
        return purchaseOrderService.addLine(id, request.productId(), request.quantity());
    }

    @Operation(summary = "Modifier la quantité d'une ligne de brouillon (la justification est conservée)")
    @PutMapping("/{id}/lines/{lineId}")
    public PurchaseOrderDetail updateLine(@PathVariable Long id, @PathVariable Long lineId,
                                          @Valid @RequestBody UpdateLineRequest request) {
        return purchaseOrderService.updateLine(id, lineId, request.quantity());
    }

    @Operation(summary = "Retirer une ligne d'un brouillon")
    @DeleteMapping("/{id}/lines/{lineId}")
    public PurchaseOrderDetail removeLine(@PathVariable Long id, @PathVariable Long lineId) {
        return purchaseOrderService.removeLine(id, lineId);
    }

    // L'utilisateur connecté est transmis : son rôle décide au-delà du seuil, et il est enregistré comme validateur
    @Operation(summary = "Valider un brouillon (au moins une ligne)",
            description = "Fixe la date de validation, le validateur et la livraison prévue (aujourd'hui + délai le plus "
                    + "long des produits du bon). 409 si le bon n'est pas un brouillon, s'il est vide ou si un produit n'est plus "
                    + "fourni par le fournisseur du bon ; 403 pour un magasinier si le total dépasse le seuil "
                    + "d'approbation (il doit soumettre le bon).")
    @PostMapping("/{id}/validate")
    public PurchaseOrderDetail validate(@PathVariable Long id, @AuthenticationPrincipal UserDetails currentUser) {
        return purchaseOrderApprovalService.validate(id, currentUser.getUsername());
    }

    @Operation(summary = "Soumettre un brouillon à l'approbation d'un responsable",
            description = "Bon dont le total dépasse le seuil d'approbation. Il passe au statut PENDING_APPROVAL et "
                    + "n'est plus modifiable ; les responsables sont notifiés. 409 si le bon n'est pas un brouillon, "
                    + "s'il est vide, si un produit n'est plus fourni par le fournisseur du bon ou si le total ne "
                    + "dépasse pas le seuil (le valider directement).")
    @PostMapping("/{id}/submit")
    public PurchaseOrderDetail submit(@PathVariable Long id, @AuthenticationPrincipal UserDetails currentUser) {
        return purchaseOrderApprovalService.submit(id, currentUser.getUsername());
    }

    @Operation(summary = "Retirer une demande d'approbation (le bon redevient un brouillon modifiable)",
            description = "409 si le bon n'est pas à approuver.")
    @PostMapping("/{id}/withdraw")
    public PurchaseOrderDetail withdraw(@PathVariable Long id) {
        return purchaseOrderApprovalService.withdraw(id);
    }

    @Operation(summary = "Approuver un bon à approuver (responsable uniquement)",
            description = "Le bon est validé : date de validation, validateur et livraison prévue (aujourd'hui + délai "
                    + "le plus long des produits du bon) ; les magasiniers sont notifiés. 403 pour un magasinier ; 409 si le bon n'est "
                    + "pas à approuver, s'il est vide ou si un produit n'est plus fourni par le fournisseur du bon.")
    @PostMapping("/{id}/approve")
    public PurchaseOrderDetail approve(@PathVariable Long id, @AuthenticationPrincipal UserDetails currentUser) {
        return purchaseOrderApprovalService.approve(id, currentUser.getUsername());
    }

    @Operation(summary = "Refuser un bon à approuver, avec un motif (responsable uniquement)",
            description = "Le bon redevient un brouillon ; le motif (1 à 500 caractères) est affiché au magasinier, "
                    + "qui est notifié. 403 pour un magasinier ; 400 si le motif est absent, blanc ou trop long ; "
                    + "409 si le bon n'est pas à approuver.")
    @PostMapping("/{id}/reject")
    public PurchaseOrderDetail reject(@PathVariable Long id, @Valid @RequestBody RejectPurchaseOrderRequest request,
                                      @AuthenticationPrincipal UserDetails currentUser) {
        return purchaseOrderApprovalService.reject(id, currentUser.getUsername(), request.reason());
    }

    @Operation(summary = "Annuler un bon validé (rien n'a encore été reçu ; responsable uniquement)",
            description = "403 pour un magasinier ; 409 pour tout autre statut que VALIDATED.")
    @PostMapping("/{id}/cancel")
    public PurchaseOrderDetail cancel(@PathVariable Long id) {
        return purchaseOrderService.cancel(id);
    }

    // L'utilisateur connecté est transmis au service : il est l'auteur des entrées de stock créées
    @Operation(summary = "Réceptionner une livraison (totale ou partielle)",
            description = "Bon validé ou partiellement reçu uniquement. Pour chaque ligne livrée : quantité reçue "
                    + "MAINTENANT (une ligne absente n'a rien reçu). Crée une entrée de stock par ligne (motif "
                    + "« Réception du bon BC-AAAA-NNNN »). Statut obtenu : RECEIVED si tout est arrivé, sinon "
                    + "PARTIALLY_RECEIVED. 409 si le statut ne permet pas la réception, si une ligne figure deux fois "
                    + "ou si une quantité dépasse le reste à recevoir (un surplus se saisit par un mouvement de stock) ; "
                    + "404 si une ligne n'appartient pas au bon. En cas d'erreur, rien n'est enregistré.")
    @PostMapping("/{id}/receptions")
    public PurchaseOrderDetail receive(@PathVariable Long id, @Valid @RequestBody ReceptionRequest request,
                                       @AuthenticationPrincipal UserDetails currentUser) {
        return receptionService.receive(id, request.lines(), currentUser.getUsername());
    }

    @Operation(summary = "Solder un bon partiellement reçu (le reste ne sera jamais livré)",
            description = "Le bon passe au statut CLOSED : son reliquat ne compte plus comme « déjà en commande » "
                    + "et il n'est plus jamais en retard. 409 pour tout autre statut que PARTIALLY_RECEIVED.")
    @PostMapping("/{id}/close")
    public PurchaseOrderDetail close(@PathVariable Long id) {
        return receptionService.close(id);
    }

    @Operation(summary = "Supprimer un brouillon (un bon validé ne se supprime pas : seul un responsable peut l'annuler)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        purchaseOrderService.delete(id);
    }

    @Operation(summary = "Télécharger le bon de commande en PDF (refusé pour un brouillon ou un bon annulé)")
    // Pas de « produces = application/pdf » ici : Spring l'appliquerait aussi aux réponses d'erreur,
    // et ne pourrait plus renvoyer le message JSON d'un 404 ou d'un 409. Le type est fixé dans la réponse.
    @GetMapping("/{id}/pdf")
    public ResponseEntity<byte[]> downloadPdf(@PathVariable Long id) {
        PurchaseOrderPdf pdf = purchaseOrderPdfService.generate(id);
        // attachment : le navigateur propose d'enregistrer le fichier, sous le nom de la référence du bon
        ContentDisposition disposition = ContentDisposition.attachment().filename(pdf.fileName()).build();
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(pdf.content());
    }
}
