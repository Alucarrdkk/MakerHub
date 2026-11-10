package be.makerhub.user;

import java.util.List;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import be.makerhub.user.dto.CreateUserRequest;
import be.makerhub.user.dto.UpdateUserRequest;
import be.makerhub.user.dto.UserResponse;

/**
 * Gestion des comptes utilisateurs. L'accès (rôle RESPONSABLE) est contrôlé dans SecurityConfig.
 */
@Tag(name = "Utilisateurs", description = "Gestion des comptes (réservée au responsable)")
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @Operation(summary = "Lister les comptes")
    @GetMapping
    public List<UserResponse> findAll() {
        return userService.findAll();
    }

    @Operation(summary = "Créer un compte")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UserResponse create(@Valid @RequestBody CreateUserRequest request) {
        return userService.create(request);
    }

    // Pour update et delete, l'utilisateur connecté est transmis au service : il ne peut ni changer
    // le rôle de son propre compte, ni le supprimer
    @Operation(summary = "Modifier un compte (sauf son propre rôle)")
    @PutMapping("/{id}")
    public UserResponse update(@PathVariable Long id, @Valid @RequestBody UpdateUserRequest request,
                               @AuthenticationPrincipal UserDetails currentUser) {
        return userService.update(id, request, currentUser.getUsername());
    }

    @Operation(summary = "Supprimer un compte (sauf le sien)")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id, @AuthenticationPrincipal UserDetails currentUser) {
        userService.delete(id, currentUser.getUsername());
    }
}
