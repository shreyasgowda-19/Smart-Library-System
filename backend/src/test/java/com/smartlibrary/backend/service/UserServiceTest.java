package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.CreateUserRequest;
import com.smartlibrary.backend.dto.ResetPasswordRequest;
import com.smartlibrary.backend.dto.UserResponse;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.DuplicateEmailException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;

    private PasswordEncoder passwordEncoder;
    private UserService userService;

    @BeforeEach
    void setUp() {
        passwordEncoder = new BCryptPasswordEncoder();
        userService = new UserService(userRepository, passwordEncoder);
    }

    @Test
    void createUserHashesPasswordAndNormalizesEmail() {
        CreateUserRequest request = new CreateUserRequest(
                "  Alice Johnson  ",
                "  Alice.Johnson@Example.COM ",
                "StrongPass123!",
                UserRole.LIBRARIAN
        );

        when(userRepository.existsByEmailIgnoreCase("alice.johnson@example.com")).thenReturn(false);
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> {
            User saved = invocation.getArgument(0);
            saved.setId(1L);
            saved.setCreatedAt(Instant.now());
            saved.setUpdatedAt(Instant.now());
            return saved;
        });

        UserResponse response = userService.createUser(request);

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(userCaptor.capture());
        User persistedUser = userCaptor.getValue();

        assertEquals("Alice Johnson", persistedUser.getFullName());
        assertEquals("alice.johnson@example.com", persistedUser.getEmail());
        assertEquals(UserRole.LIBRARIAN, persistedUser.getRole());
        assertNotEquals("StrongPass123!", persistedUser.getPassword());
        assertTrue(passwordEncoder.matches("StrongPass123!", persistedUser.getPassword()));

        assertEquals(1L, response.id());
        assertEquals("Alice Johnson", response.fullName());
        assertEquals("alice.johnson@example.com", response.email());
        assertEquals(UserRole.LIBRARIAN, response.role());
    }

    @Test
    void createUserThrowsDuplicateEmailExceptionWhenEmailAlreadyExists() {
        CreateUserRequest request = new CreateUserRequest(
                "Bob Smith",
                "bob@example.com",
                "StrongPass123!",
                UserRole.STUDENT
        );

        when(userRepository.existsByEmailIgnoreCase("bob@example.com")).thenReturn(true);

        assertThrows(DuplicateEmailException.class, () -> userService.createUser(request));
        verify(userRepository, never()).save(any(User.class));
    }

    @Test
    void getUsersReturnsAllUsersWhenRoleIsNull() {
        User admin = buildUser(1L, "Admin User", "admin@example.com", UserRole.ADMIN);
        User student = buildUser(2L, "Student User", "student@example.com", UserRole.STUDENT);

        when(userRepository.findAll()).thenReturn(List.of(admin, student));

        List<UserResponse> result = userService.getUsers(null);

        assertEquals(2, result.size());
        assertEquals(UserRole.ADMIN, result.get(0).role());
        assertEquals(UserRole.STUDENT, result.get(1).role());
    }

    @Test
    void getUsersFiltersByRoleWhenProvided() {
        User student = buildUser(2L, "Student User", "student@example.com", UserRole.STUDENT);
        when(userRepository.findAllByRole(UserRole.STUDENT)).thenReturn(List.of(student));

        List<UserResponse> result = userService.getUsers(UserRole.STUDENT);

        assertEquals(1, result.size());
        assertEquals("student@example.com", result.get(0).email());
        verify(userRepository).findAllByRole(UserRole.STUDENT);
    }

    @Test
    void getUserByIdThrowsResourceNotFoundWhenMissing() {
        when(userRepository.findById(99L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> userService.getUserById(99L));
    }

    @Test
    void resetPasswordHashesNewPasswordWithBcryptAndSavesUser() {
        User user = buildUser(2L, "Rahul Sharma", "rahul@student.com", UserRole.STUDENT);
        when(userRepository.findById(2L)).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(invocation -> invocation.getArgument(0));

        userService.resetPassword(2L, new ResetPasswordRequest("NewStudentPass#2026"));

        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        User saved = captor.getValue();
        assertNotEquals("NewStudentPass#2026", saved.getPassword());
        assertTrue(passwordEncoder.matches("NewStudentPass#2026", saved.getPassword()));
    }

    @Test
    void resetPasswordThrowsResourceNotFoundWhenUserMissing() {
        when(userRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class,
                () -> userService.resetPassword(999L, new ResetPasswordRequest("NewPass#2026")));
        verify(userRepository, never()).save(any(User.class));
    }

    private User buildUser(Long id, String fullName, String email, UserRole role) {
        User user = new User(fullName, email, "$2a$10$hashedpassword", role);
        user.setId(id);
        user.setCreatedAt(Instant.now());
        user.setUpdatedAt(Instant.now());
        return user;
    }
}
