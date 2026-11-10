package be.makerhub.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import be.makerhub.common.BusinessRuleException;
import be.makerhub.common.ResourceNotFoundException;
import be.makerhub.user.dto.CreateUserRequest;
import be.makerhub.user.dto.UpdateUserRequest;
import be.makerhub.user.dto.UserResponse;

/**
 * Tests unitaires des règles métier de UserService.
 * Le repository et l'encodeur de mots de passe sont simulés (mocks) : aucune base ni Spring.
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @InjectMocks
    private UserService userService;

    @Test
    void create_whenUsernameAlreadyExists_throwsBusinessRuleException() {
        when(userRepository.existsByUsername("magasinier")).thenReturn(true);
        var request = new CreateUserRequest("magasinier", "password123", "Marc", Role.MAGASINIER);

        assertThatThrownBy(() -> userService.create(request))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("déjà utilisé");
        verify(userRepository, never()).save(any());
    }

    @Test
    void create_whenUsernameIsFree_savesHashedPassword() {
        when(userRepository.existsByUsername("nouveau")).thenReturn(false);
        when(passwordEncoder.encode("password123")).thenReturn("hashed-password");
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));
        var request = new CreateUserRequest("nouveau", "password123", "Nouvel Utilisateur", Role.MAGASINIER);

        UserResponse response = userService.create(request);

        ArgumentCaptor<User> savedUser = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(savedUser.capture());
        assertThat(savedUser.getValue().getPasswordHash()).isEqualTo("hashed-password");
        assertThat(response.username()).isEqualTo("nouveau");
        assertThat(response.role()).isEqualTo(Role.MAGASINIER);
    }

    @Test
    void update_whenPasswordIsEmpty_keepsCurrentPassword() {
        User user = new User("magasinier", "old-hash", "Marc", Role.MAGASINIER);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        userService.update(1L, new UpdateUserRequest("Marc Modifié", Role.RESPONSABLE, ""), "responsable");

        assertThat(user.getPasswordHash()).isEqualTo("old-hash");
        assertThat(user.getFullName()).isEqualTo("Marc Modifié");
        assertThat(user.getRole()).isEqualTo(Role.RESPONSABLE);
        verify(passwordEncoder, never()).encode(anyString());
    }

    @Test
    void update_whenPasswordIsGiven_storesNewHash() {
        User user = new User("magasinier", "old-hash", "Marc", Role.MAGASINIER);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("newPassword1")).thenReturn("new-hash");

        userService.update(1L, new UpdateUserRequest("Marc", Role.MAGASINIER, "newPassword1"), "responsable");

        assertThat(user.getPasswordHash()).isEqualTo("new-hash");
    }

    @Test
    void update_whenIdIsUnknown_throwsResourceNotFoundException() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());
        var request = new UpdateUserRequest("Marc", Role.MAGASINIER, "");

        assertThatThrownBy(() -> userService.update(99L, request, "responsable"))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void update_whenChangingOwnRole_throwsBusinessRuleException() {
        User user = new User("responsable", "hash", "Rita", Role.RESPONSABLE);
        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        var request = new UpdateUserRequest("Rita", Role.MAGASINIER, "");

        assertThatThrownBy(() -> userService.update(2L, request, "responsable"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("rôle");
        assertThat(user.getRole()).isEqualTo(Role.RESPONSABLE);
    }

    @Test
    void update_whenChangingOwnNameAndPassword_isAllowed() {
        User user = new User("responsable", "old-hash", "Rita", Role.RESPONSABLE);
        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(passwordEncoder.encode("newPassword1")).thenReturn("new-hash");

        userService.update(2L, new UpdateUserRequest("Rita Modifiée", Role.RESPONSABLE, "newPassword1"), "responsable");

        assertThat(user.getFullName()).isEqualTo("Rita Modifiée");
        assertThat(user.getPasswordHash()).isEqualTo("new-hash");
    }

    @Test
    void delete_whenDeletingOwnAccount_throwsBusinessRuleException() {
        User user = new User("responsable", "hash", "Rita", Role.RESPONSABLE);
        when(userRepository.findById(2L)).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> userService.delete(2L, "responsable"))
                .isInstanceOf(BusinessRuleException.class);
        verify(userRepository, never()).delete(any());
    }

    @Test
    void delete_whenDeletingAnotherAccount_deletesIt() {
        User user = new User("magasinier", "hash", "Marc", Role.MAGASINIER);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        userService.delete(1L, "responsable");

        verify(userRepository).delete(user);
    }

    @Test
    void delete_whenIdIsUnknown_throwsResourceNotFoundException() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.delete(99L, "responsable"))
                .isInstanceOf(ResourceNotFoundException.class);
    }
}
