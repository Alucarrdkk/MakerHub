package be.makerhub.ai;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.ai.dto.AssistantChatRequest;
import be.makerhub.ai.dto.AssistantChatResponse;
import be.makerhub.ai.dto.AssistantStatusResponse;

/**
 * Assistant IA, accessible à tout utilisateur connecté (magasinier et responsable).
 */
@Tag(name = "Assistant IA", description = """
        Questions en langage naturel sur le stock, les prévisions et les bons de commande. Le modèle (Claude ou \
        Gemini, au choix de l'utilisateur à chaque question ; par défaut AI_PROVIDER) n'accède aux données que \
        par des outils qui appellent les services de MakerHub (jamais de SQL). Sa seule écriture possible : \
        préparer un bon en BROUILLON pour un fournisseur, avec les quantités calculées par MakerHub ; il ne soumet, \
        n'approuve, ne refuse, ne valide, n'annule, ne supprime ni ne réceptionne aucun bon. Le serveur ne garde \
        aucune conversation : le client renvoie les derniers échanges à chaque question.""")
@RestController
@RequestMapping("/api/assistant")
public class AssistantController {

    private final AssistantService assistantService;

    public AssistantController(AssistantService assistantService) {
        this.assistantService = assistantService;
    }

    @Operation(summary = "État de l'assistant : fournisseurs disponibles et fournisseur par défaut",
            description = "providers : Claude (anthropic) puis Gemini (google-genai), avec leur modèle et configured = "
                    + "clé API renseignée (ni not-set, ni vide). configured = au moins un fournisseur configuré. "
                    + "provider / model : fournisseur par défaut = AI_PROVIDER s'il est configuré, sinon le premier "
                    + "fournisseur configuré, sinon AI_PROVIDER tel quel (configured = false).")
    @GetMapping("/status")
    public AssistantStatusResponse status() {
        return assistantService.status();
    }

    // L'utilisateur connecté est transmis au service : il est nommé dans les consignes et devient
    // l'auteur d'un brouillon préparé par l'assistant
    @Operation(summary = "Poser une question à l'assistant",
            description = "message : 1 à 2000 caractères. history : 10 messages au plus (4000 caractères chacun), "
                    + "nombre pair, alternance USER, ASSISTANT… commençant par USER (sinon 400). provider : "
                    + "facultatif, anthropic ou google-genai (absent = fournisseur par défaut ; inconnu = 400). "
                    + "Réponse : draftOrders = brouillons préparés pendant cette question ; sources = données "
                    + "consultées ; truncated = réponse coupée par la limite de longueur ; provider / model = "
                    + "fournisseur et modèle qui ont répondu. Erreurs : 503 fournisseur choisi (ou tous) sans clé "
                    + "API ; 422 refus du modèle ou trop d'appels d'outils ; 502 erreur du fournisseur d'IA ; "
                    + "504 échéance de 90 s dépassée.")
    @PostMapping("/chat")
    public AssistantChatResponse chat(@Valid @RequestBody AssistantChatRequest request,
                                      @AuthenticationPrincipal UserDetails currentUser) {
        return assistantService.chat(request, currentUser.getUsername());
    }
}
