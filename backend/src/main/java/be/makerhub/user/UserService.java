package be.makerhub.user;

import java.util.List;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.user.dto.CreateUserRequest;
import be.makerhub.user.dto.UpdateUserRequest;
import be.makerhub.user.dto.UserResponse;

/**
 * Règles métier de la gestion des comptes.
 * Les mots de passe sont toujours hachés ici avant d'être enregistrés.
 */
@Service
@Transactional(readOnly = true)
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public List<UserResponse> findAll() {
        return userRepository.findAllByOrderByUsernameAsc().stream()
                .map(UserMapper::toResponse)
                .toList();
    }

    public UserResponse findByUsername(String username) {
        return UserMapper.toResponse(getByUsername(username));
    }

    /** Entité d'un utilisateur ; utilisé aussi pour enregistrer l'auteur d'un bon de commande. */
    public User getByUsername(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur introuvable : " + username));
    }

    /** Compte s'il existe encore : pour garder la trace d'une action dont l'auteur a pu être supprimé entre-temps. */
    public Optional<User> findEntityByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    @Transactional
    public UserResponse create(CreateUserRequest request) {
        if (userRepository.existsByUsername(request.username())) {
            throw new BusinessRuleException("Le nom d'utilisateur « " + request.username() + " » est déjà utilisé");
        }
        User user = new User(
                request.username(),
                passwordEncoder.encode(request.password()),
                request.fullName(),
                request.role());
        return UserMapper.toResponse(userRepository.save(user));
    }

    /**
     * Modifie un compte. On interdit de changer le rôle de son propre compte : un responsable
     * qui se rétrograderait perdrait l'accès à la gestion des comptes (comme pour la suppression).
     */
    @Transactional
    public UserResponse update(Long id, UpdateUserRequest request, String currentUsername) {
        User user = getUser(id);
        if (user.getUsername().equals(currentUsername) && user.getRole() != request.role()) {
            throw new BusinessRuleException("Vous ne pouvez pas modifier le rôle de votre propre compte");
        }
        user.setFullName(request.fullName());
        user.setRole(request.role());
        // Mot de passe absent ou vide : on garde l'ancien
        if (request.password() != null && !request.password().isEmpty()) {
            user.setPasswordHash(passwordEncoder.encode(request.password()));
        }
        // Pas besoin de save() : l'entité est suivie par JPA et sera mise à jour à la fin de la transaction
        return UserMapper.toResponse(user);
    }

    /**
     * Supprime un compte. On interdit la suppression de son propre compte pour éviter
     * qu'un responsable se retire lui-même l'accès (et ne laisse plus aucun gestionnaire des comptes).
     */
    @Transactional
    public void delete(Long id, String currentUsername) {
        User user = getUser(id);
        if (user.getUsername().equals(currentUsername)) {
            throw new BusinessRuleException("Vous ne pouvez pas supprimer votre propre compte");
        }
        userRepository.delete(user);
    }

    private User getUser(Long id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Utilisateur introuvable (id " + id + ")"));
    }
}
