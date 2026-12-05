package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.UserRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Request payload for creating a new user.
 */
public record CreateUserRequest(
        @NotBlank(message = "Full name is required")
        @Size(min = 2, max = 120, message = "Full name must be between 2 and 120 characters")
        String fullName,

        @NotBlank(message = "Email is required")
        @Email(message = "Email must be a valid email address")
        @Size(max = 255, message = "Email must not exceed 255 characters")
        String email,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        String password,

        @NotNull(message = "Role is required")
        UserRole role,

        @Size(max = 30, message = "USN must not exceed 30 characters")
        String usn,

        Boolean usnProvisional,

        Boolean mustChangePassword
) {

    public CreateUserRequest(String fullName, String email, String password, UserRole role) {
        this(fullName, email, password, role, null, null, null);
    }
}
