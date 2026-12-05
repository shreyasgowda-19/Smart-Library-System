package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;

/**
 * Authenticated user profile payload returned by /api/auth/me and /api/auth/change-password.
 */
public record AuthProfileResponse(
        Long id,
        String fullName,
        String email,
        String usn,
        boolean usnProvisional,
        UserRole role,
        boolean mustChangePassword
) {

    public static AuthProfileResponse from(User user) {
        return new AuthProfileResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getUsn(),
                user.isUsnProvisional(),
                user.getRole(),
                user.isMustChangePassword()
        );
    }
}
