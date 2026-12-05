package com.smartlibrary.backend.security;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CustomUserDetailsServiceTest {

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CustomUserDetailsService customUserDetailsService;

    @Test
    void loadUserByUsernameReturnsUserDetailsWithRoleAuthority() {
        User user = new User("Admin User", "admin@example.com", "$2a$10$hash", UserRole.ADMIN);
        when(userRepository.findByEmailIgnoreCase("admin@example.com")).thenReturn(Optional.of(user));

        UserDetails details = customUserDetailsService.loadUserByUsername("  ADMIN@example.com ");

        assertEquals("admin@example.com", details.getUsername());
        assertEquals("$2a$10$hash", details.getPassword());
        assertTrue(details instanceof LibraryUserDetails);
        assertTrue(details.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())));
    }

    @Test
    void loadUserByUsnReturnsCanonicalEmailPrincipalAndFlags() {
        User student = new User("Test Student Two", "student2@example.com", "$2a$10$studenthash", UserRole.STUDENT);
        student.setId(10L);
        student.setUsn("4GH00CS002");
        student.setMustChangePassword(true);

        when(userRepository.findByEmailIgnoreCase("4gh00cs002")).thenReturn(Optional.empty());
        when(userRepository.findByUsnIgnoreCase("4GH00CS002")).thenReturn(Optional.of(student));

        UserDetails details = customUserDetailsService.loadUserByUsername("  4gh00cs002 ");

        assertEquals("student2@example.com", details.getUsername());
        assertEquals("$2a$10$studenthash", details.getPassword());
        assertTrue(details instanceof LibraryUserDetails);
        assertTrue(((LibraryUserDetails) details).isMustChangePassword());
        assertEquals("4GH00CS002", ((LibraryUserDetails) details).getUsn());
        assertTrue(details.getAuthorities().stream()
                .anyMatch(a -> "ROLE_STUDENT".equals(a.getAuthority())));
    }

    @Test
    void loadUserByUsernameThrowsWhenUserMissing() {
        when(userRepository.findByEmailIgnoreCase("missing@example.com")).thenReturn(Optional.empty());
        when(userRepository.findByUsnIgnoreCase("MISSING@EXAMPLE.COM")).thenReturn(Optional.empty());

        assertThrows(UsernameNotFoundException.class,
                () -> customUserDetailsService.loadUserByUsername("missing@example.com"));
    }
}
