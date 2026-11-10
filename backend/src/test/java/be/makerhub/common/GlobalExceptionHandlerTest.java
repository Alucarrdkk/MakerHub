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
import org.springframework.web.bind.annotation.RestController;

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

    @RestController
    static class FailingController {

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
