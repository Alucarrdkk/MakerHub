package be.makerhub.common;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.ai.AiException;
import be.makerhub.ai.AiFailure;

/**
 * Tests du GlobalExceptionHandler sans base ni sécurité : un faux contrôleur lève chaque exception
 * et l'on vérifie le code HTTP produit par le handler.
 */
class GlobalExceptionHandlerTest {

    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new FailingController())
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void unexpectedException_returns500WithGenericMessage() throws Exception {
        mockMvc.perform(get("/unexpected"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.message").value("Erreur interne du serveur"));
    }

    @Test
    void dataIntegrityViolation_returns409() throws Exception {
        mockMvc.perform(get("/data-integrity"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    /** Interblocage résolu par PostgreSQL (une transaction annulée) ou verrou non obtenu : 409, pas 500. */
    @Test
    void deadlockOrLockFailure_returns409AskingToRetry() throws Exception {
        for (String url : new String[] {"/deadlock", "/cannot-acquire-lock"}) {
            mockMvc.perform(get(url))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.status").value(409))
                    .andExpect(jsonPath("$.message").value("L'opération est entrée en conflit avec une autre : réessayez"));
        }
    }

    @Test
    void badCredentials_returns401WithLoginMessage() throws Exception {
        mockMvc.perform(get("/bad-credentials"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Identifiant ou mot de passe incorrect"));
    }

    @Test
    void technicalFailureDuringLogin_returns500NotUnauthorized() throws Exception {
        mockMvc.perform(get("/internal-authentication"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("Erreur interne du serveur"));
    }

    @Test
    void accessDenied_isRethrownForSpringSecurity() {
        // Sans chaîne de sécurité dans ce test, l'exception relancée remonte jusqu'à MockMvc :
        // dans l'application, c'est Spring Security qui la reçoit et répond 403
        assertThatThrownBy(() -> mockMvc.perform(get("/access-denied")))
                .hasCauseInstanceOf(AccessDeniedException.class);
    }

    /** Demande mal formée détectée par un service (ex. historique de conversation) : 400 avec son message. */
    @Test
    void invalidRequest_returns400WithItsMessage() throws Exception {
        mockMvc.perform(get("/invalid-request"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Historique de conversation invalide"));
    }

    /** Chaque échec d'un appel à l'IA a son code HTTP et son message français, prêt à afficher. */
    @Test
    void aiFailures_returnTheirStatusAndFrenchMessage() throws Exception {
        assertAiFailure(AiFailure.NOT_CONFIGURED, 503, "L'assistant IA n'est pas configuré : renseignez au moins une "
                + "clé API (ANTHROPIC_API_KEY pour Claude, GEMINI_API_KEY pour Gemini) dans le fichier .env, puis "
                + "redémarrez l'application.");
        assertAiFailure(AiFailure.REFUSED, 422, "L'assistant n'a pas pu répondre à cette demande. Reformulez-la "
                + "en restant sur le stock, les prévisions ou les commandes.");
        assertAiFailure(AiFailure.TOO_MANY_STEPS, 422, "La question demande trop de recherches à la fois : "
                + "précisez-la (un produit, un fournisseur ou un bon).");
        assertAiFailure(AiFailure.TOO_COMPLEX, 422, "La question demande trop de travail en une fois : "
                + "reformulez-la plus précisément.");
        assertAiFailure(AiFailure.PROVIDER_ERROR, 502, "Le service d'IA a renvoyé une erreur. Réessayez dans un "
                + "instant ; si le problème persiste, vérifiez la clé API.");
        assertAiFailure(AiFailure.TIMEOUT, 504, "L'assistant n'a pas répondu à temps. Réessayez avec une question "
                + "plus précise. Si vous aviez demandé un bon, vérifiez la liste des brouillons.");
    }

    /** La cause technique (message du SDK) n'est jamais renvoyée au client. */
    @Test
    void aiFailure_neverExposesTheTechnicalCause() throws Exception {
        mockMvc.perform(get("/ai-with-cause"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.message").value(AiFailure.PROVIDER_ERROR.getMessage()));
    }

    private void assertAiFailure(AiFailure failure, int status, String message) throws Exception {
        mockMvc.perform(get("/ai/" + failure.name()))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.message").value(message));
    }

    @RestController
    static class FailingController {

        @GetMapping("/invalid-request")
        void invalidRequest() {
            throw new InvalidRequestException("Historique de conversation invalide");
        }

        @GetMapping("/ai/{failure}")
        void ai(@PathVariable String failure) {
            throw new AiException(AiFailure.valueOf(failure));
        }

        @GetMapping("/ai-with-cause")
        void aiWithCause() {
            throw new AiException(AiFailure.PROVIDER_ERROR, new IllegalStateException("401 invalid x-api-key sk-ant"));
        }

        @GetMapping("/unexpected")
        void unexpected() {
            throw new IllegalStateException("panne simulée");
        }

        @GetMapping("/data-integrity")
        void dataIntegrity() {
            throw new DataIntegrityViolationException("duplicate key value violates unique constraint");
        }

        @GetMapping("/deadlock")
        void deadlock() {
            throw new PessimisticLockingFailureException("deadlock detected");
        }

        @GetMapping("/cannot-acquire-lock")
        void cannotAcquireLock() {
            throw new CannotAcquireLockException("could not obtain lock");
        }

        @GetMapping("/bad-credentials")
        void badCredentials() {
            throw new BadCredentialsException("Bad credentials");
        }

        @GetMapping("/internal-authentication")
        void internalAuthentication() {
            throw new InternalAuthenticationServiceException("base indisponible");
        }

        @GetMapping("/access-denied")
        void accessDenied() {
            throw new AccessDeniedException("Access Denied");
        }
    }
}
