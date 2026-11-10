package be.makerhub.auth;

import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.auth.dto.LoginRequest;
import be.makerhub.auth.dto.LoginResponse;
import be.makerhub.user.dto.UserResponse;

/**
 * Connexion (publique) et récupération de l'utilisateur connecté.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    // @SecurityRequirements() vide : route publique, Swagger n'affiche pas de cadenas
    // (sinon elle hériterait de l'exigence « bearerAuth » déclarée globalement dans OpenApiConfig)
    @SecurityRequirements()
    @PostMapping("/login")
    public LoginResponse login(@Valid @RequestBody LoginRequest request) {
        return authService.login(request);
    }

    /** Permet au frontend de vérifier qu'un jeton stocké est toujours valide et de retrouver l'utilisateur. */
    @GetMapping("/me")
    public UserResponse me(@AuthenticationPrincipal UserDetails currentUser) {
        return authService.getCurrentUser(currentUser.getUsername());
    }
}
