package be.makerhub.auth;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.stereotype.Service;

import be.makerhub.auth.dto.LoginRequest;
import be.makerhub.auth.dto.LoginResponse;
import be.makerhub.security.JwtService;
import be.makerhub.user.UserService;
import be.makerhub.user.dto.UserResponse;

/**
 * Connexion et identité de l'utilisateur courant.
 */
@Service
public class AuthService {

    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final UserService userService;

    public AuthService(AuthenticationManager authenticationManager, JwtService jwtService, UserService userService) {
        this.authenticationManager = authenticationManager;
        this.jwtService = jwtService;
        this.userService = userService;
    }

    /**
     * Vérifie les identifiants puis délivre un jeton.
     * En cas d'échec, authenticate() lève une BadCredentialsException, traduite en 401 par le GlobalExceptionHandler.
     */
    public LoginResponse login(LoginRequest request) {
        authenticationManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(request.username(), request.password()));
        UserResponse user = userService.findByUsername(request.username());
        String token = jwtService.generateToken(user.username());
        return new LoginResponse(token, user);
    }

    public UserResponse getCurrentUser(String username) {
        return userService.findByUsername(username);
    }
}
