package com.smartlibrary.backend.dto;

import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;

import java.time.Instant;

/**
 * Public user response payload (excludes sensitive credential data).
 */
public record UserResponse(
        Long id,
        String fullName,
        String email,
        String usn,
        boolean usnProvisional,
        boolean mustChangePassword,
        UserRole role,
        Instant createdAt,
        Instant updatedAt
) {

    public UserResponse(
            Long id,
            String fullName,
            String email,
            UserRole role,
            Instant createdAt,
            Instant updatedAt
    ) {
        this(id, fullName, email, null, false, false, role, createdAt, updatedAt);
    }

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getFullName(),
                user.getEmail(),
                user.getUsn(),
                user.isUsnProvisional(),
                user.isMustChangePassword(),
                user.getRole(),
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
