package com.smartlibrary.backend.config;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AdminBootstrapInitializerTest {

    @Mock
    private UserRepository userRepository;

    private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Test
    void createsFirstAdminWhenNoAdminExistsAndVariablesConfigured() {
        String rawPassword = "InitialAdmin#Password2026";
        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(
                userRepository,
                passwordEncoder,
                "  System Admin  ",
                "  Admin@Library.Org ",
                rawPassword
        );

        when(userRepository.existsByRole(UserRole.ADMIN)).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("admin@library.org")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        initializer.run(new DefaultApplicationArguments());

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository, times(1)).save(captor.capture());

        User created = captor.getValue();
        assertEquals("System Admin", created.getFullName());
        assertEquals("admin@library.org", created.getEmail());
        assertEquals(UserRole.ADMIN, created.getRole());
        assertNotEquals(rawPassword, created.getPassword());
        assertTrue(passwordEncoder.matches(rawPassword, created.getPassword()));
    }

    @Test
    void doesNotCreateDuplicateAdminWhenAdminAlreadyExists() {
        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(
                userRepository,
                passwordEncoder,
                "System Admin",
                "admin@library.org",
                "InitialAdmin#Password2026"
        );

        when(userRepository.existsByRole(UserRole.ADMIN)).thenReturn(true);

        initializer.run(new DefaultApplicationArguments());
        initializer.run(new DefaultApplicationArguments());

        verify(userRepository, never()).save(any(User.class));
        verify(userRepository, never()).existsByEmailIgnoreCase(any());
    }

    @Test
    void skipsBootstrapWhenEnvironmentVariablesAreMissing() {
        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(
                userRepository,
                passwordEncoder,
                "System Admin",
                "admin@library.org",
                ""
        );

        when(userRepository.existsByRole(UserRole.ADMIN)).thenReturn(false);

        initializer.run(new DefaultApplicationArguments());

        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void skipsBootstrapWhenEmailAlreadyExistsInDatabase() {
        AdminBootstrapInitializer initializer = new AdminBootstrapInitializer(
                userRepository,
                passwordEncoder,
                "System Admin",
                "existing@library.org",
                "InitialAdmin#Password2026"
        );

        when(userRepository.existsByRole(UserRole.ADMIN)).thenReturn(false);
        when(userRepository.existsByEmailIgnoreCase("existing@library.org")).thenReturn(true);

        initializer.run(new DefaultApplicationArguments());

        verify(userRepository, never()).save(any(User.class));
    }
}
