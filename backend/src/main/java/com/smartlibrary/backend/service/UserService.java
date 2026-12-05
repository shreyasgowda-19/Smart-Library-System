package com.smartlibrary.backend.service;

import com.smartlibrary.backend.dto.AuthProfileResponse;
import com.smartlibrary.backend.dto.ChangePasswordRequest;
import com.smartlibrary.backend.dto.CreateUserRequest;
import com.smartlibrary.backend.dto.ResetPasswordRequest;
import com.smartlibrary.backend.dto.UserResponse;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.DuplicateEmailException;
import com.smartlibrary.backend.exception.DuplicateUsnException;
import com.smartlibrary.backend.exception.InvalidPasswordChangeException;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;

/**
 * Business service handling user creation, profile lookup, password changes, and retrieval.
 */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    @Transactional
    public UserResponse createUser(CreateUserRequest request) {
        String normalizedEmail = normalizeEmail(request.email());
        if (userRepository.existsByEmailIgnoreCase(normalizedEmail)) {
            throw new DuplicateEmailException("A user with email '" + normalizedEmail + "' already exists");
        }

        String normalizedUsn = normalizeUsnOrNull(request.usn());
        if (normalizedUsn != null && userRepository.existsByUsnIgnoreCase(normalizedUsn)) {
            throw new DuplicateUsnException("A user with USN '" + normalizedUsn + "' already exists");
        }

        User user = new User(
                request.fullName().trim(),
                normalizedEmail,
                passwordEncoder.encode(request.password()),
                request.role()
        );
        user.setUsn(normalizedUsn);
        user.setUsnProvisional(normalizedUsn != null && Boolean.TRUE.equals(request.usnProvisional()));
        user.setMustChangePassword(Boolean.TRUE.equals(request.mustChangePassword()));

        User savedUser = userRepository.save(user);
        return UserResponse.from(savedUser);
    }

    @Transactional(readOnly = true)
    public List<UserResponse> getUsers(UserRole role) {
        List<User> users = (role != null)
                ? userRepository.findAllByRole(role)
                : userRepository.findAll();
        return users.stream()
                .map(UserResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public UserResponse getUserById(Long id) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));
        return UserResponse.from(user);
    }

    @Transactional(readOnly = true)
    public AuthProfileResponse getAuthenticatedProfile(String authenticatedEmail) {
        User user = findAuthenticatedUserOrThrow(authenticatedEmail);
        return AuthProfileResponse.from(user);
    }

    @Transactional
    public AuthProfileResponse changeOwnPassword(String authenticatedEmail, ChangePasswordRequest request) {
        User user = findAuthenticatedUserOrThrow(authenticatedEmail);

        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new InvalidPasswordChangeException("Current password is incorrect");
        }
        if (!request.newPassword().equals(request.confirmPassword())) {
            throw new InvalidPasswordChangeException("New password and confirmation do not match");
        }
        if (request.newPassword().equals(request.currentPassword())
                || passwordEncoder.matches(request.newPassword(), user.getPassword())) {
            throw new InvalidPasswordChangeException("New password must be different from your current password");
        }

        user.setPassword(passwordEncoder.encode(request.newPassword()));
        user.setMustChangePassword(false);
        User saved = userRepository.save(user);
        return AuthProfileResponse.from(saved);
    }

    @Transactional
    public void resetPassword(Long id, ResetPasswordRequest request) {
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + id));
        user.setPassword(passwordEncoder.encode(request.password()));
        userRepository.save(user);
    }

    private User findAuthenticatedUserOrThrow(String authenticatedEmail) {
        if (authenticatedEmail == null || authenticatedEmail.isBlank()) {
            throw new ResourceNotFoundException("Authenticated user account was not found");
        }
        String normalizedEmail = normalizeEmail(authenticatedEmail);
        return userRepository.findByEmailIgnoreCase(normalizedEmail)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with email: " + normalizedEmail));
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeUsnOrNull(String usn) {
        if (usn == null) {
            return null;
        }
        String trimmed = usn.trim();
        return trimmed.isEmpty() ? null : trimmed.toUpperCase(Locale.ROOT);
    }
}
