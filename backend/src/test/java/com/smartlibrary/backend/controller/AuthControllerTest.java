package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.AuthProfileResponse;
import com.smartlibrary.backend.dto.ChangePasswordRequest;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.exception.InvalidPasswordChangeException;
import com.smartlibrary.backend.repository.UserRepository;
import com.smartlibrary.backend.security.CustomUserDetailsService;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.BookService;
import com.smartlibrary.backend.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({AuthController.class, BookController.class})
@Import({
        SecurityConfig.class,
        CorsConfig.class,
        CustomUserDetailsService.class,
        GlobalExceptionHandler.class
})
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private UserService userService;

    @MockitoBean
    private BookService bookService;

    @Test
    void studentWithMustChangePasswordCanFetchProfileAndChangePasswordUsingUsn() throws Exception {
        User student = new User(
                "Test Student One",
                "student1@example.com",
                passwordEncoder.encode("SyntheticTestPass#2026"),
                UserRole.STUDENT
        );
        student.setId(21L);
        student.setUsn("4GH00CS001");
        student.setUsnProvisional(true);
        student.setMustChangePassword(true);

        when(userRepository.findByEmailIgnoreCase("4gh00cs001")).thenReturn(Optional.empty());
        when(userRepository.findByUsnIgnoreCase("4GH00CS001")).thenReturn(Optional.of(student));
        when(userService.getAuthenticatedProfile("student1@example.com"))
                .thenReturn(AuthProfileResponse.from(student));

        AuthProfileResponse updatedProfile = new AuthProfileResponse(
                21L,
                "Test Student One",
                "student1@example.com",
                "4GH00CS001",
                true,
                UserRole.STUDENT,
                false
        );
        when(userService.changeOwnPassword(eq("student1@example.com"), any(ChangePasswordRequest.class)))
                .thenReturn(updatedProfile);

        // /api/auth/me succeeds when mustChangePassword=true
        mockMvc.perform(get("/api/auth/me")
                        .with(httpBasic("4gh00cs001", "SyntheticTestPass#2026")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("student1@example.com"))
                .andExpect(jsonPath("$.usn").value("4GH00CS001"))
                .andExpect(jsonPath("$.usnProvisional").value(true))
                .andExpect(jsonPath("$.mustChangePassword").value(true));

        // Protected library endpoint is blocked until password is changed
        mockMvc.perform(get("/api/books")
                        .with(httpBasic("4GH00CS001", "SyntheticTestPass#2026")))
                .andExpect(status().isForbidden());

        // /api/auth/change-password succeeds and resolves canonical email principal
        String payload = """
                {
                  "currentPassword": "SyntheticTestPass#2026",
                  "newPassword": "NewSecurePassword#99",
                  "confirmPassword": "NewSecurePassword#99"
                }
                """;
        mockMvc.perform(post("/api/auth/change-password")
                        .with(httpBasic("4GH00CS001", "SyntheticTestPass#2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mustChangePassword").value(false))
                .andExpect(jsonPath("$.email").value("student1@example.com"));

        verify(userService).changeOwnPassword(eq("student1@example.com"), any(ChangePasswordRequest.class));
    }

    @Test
    void changePasswordRejectsIncorrectCurrentPasswordWithBadRequest() throws Exception {
        User student = new User(
                "Test Student Two",
                "student2@example.com",
                passwordEncoder.encode("SyntheticTestPass#2026"),
                UserRole.STUDENT
        );
        student.setId(22L);
        student.setUsn("4GH00CS002");
        student.setMustChangePassword(true);

        when(userRepository.findByEmailIgnoreCase("4gh00cs002")).thenReturn(Optional.empty());
        when(userRepository.findByUsnIgnoreCase("4GH00CS002")).thenReturn(Optional.of(student));
        when(userService.changeOwnPassword(eq("student2@example.com"), any(ChangePasswordRequest.class)))
                .thenThrow(new InvalidPasswordChangeException("New password and confirmation do not match"));

        String payload = """
                {
                  "currentPassword": "SyntheticTestPass#2026",
                  "newPassword": "NewSecurePassword#99",
                  "confirmPassword": "MismatchPassword#99"
                }
                """;
        mockMvc.perform(post("/api/auth/change-password")
                        .with(httpBasic("4GH00CS002", "SyntheticTestPass#2026"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("New password and confirmation do not match"));
    }

    @Test
    void unauthenticatedRequestsToAuthEndpointsReturnUnauthorized() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/change-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isUnauthorized());
    }
}
