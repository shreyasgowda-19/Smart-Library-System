package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.dto.AuthProfileResponse;
import com.smartlibrary.backend.dto.ChangePasswordRequest;
import com.smartlibrary.backend.service.UserService;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * REST controller for authenticated user identity and mandatory/self-service password changes.
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final UserService userService;

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public ResponseEntity<AuthProfileResponse> getProfile(Authentication authentication) {
        return ResponseEntity.ok(userService.getAuthenticatedProfile(authentication.getName()));
    }

    @PostMapping("/change-password")
    public ResponseEntity<AuthProfileResponse> changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            Authentication authentication
    ) {
        return ResponseEntity.ok(userService.changeOwnPassword(authentication.getName(), request));
    }
}
