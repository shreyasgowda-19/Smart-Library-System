package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.CreateUserRequest;
import com.smartlibrary.backend.dto.ResetPasswordRequest;
import com.smartlibrary.backend.dto.UserResponse;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.DuplicateEmailException;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.exception.ResourceNotFoundException;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(UserController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class UserControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private UserService userService;

    @Test
    @WithMockUser(roles = "ADMIN")
    void createUserAsAdminReturnsCreatedAndExcludesPassword() throws Exception {
        UserResponse response = new UserResponse(
                1L,
                "Jane Doe",
                "jane.doe@example.com",
                UserRole.STUDENT,
                Instant.now(),
                Instant.now()
        );
        when(userService.createUser(any(CreateUserRequest.class))).thenReturn(response);

        String payload = """
                {
                  "fullName": "Jane Doe",
                  "email": "jane.doe@example.com",
                  "password": "SecurePassword123!",
                  "role": "STUDENT"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.fullName").value("Jane Doe"))
                .andExpect(jsonPath("$.email").value("jane.doe@example.com"))
                .andExpect(jsonPath("$.role").value("STUDENT"))
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    @WithMockUser(roles = "LIBRARIAN")
    void createUserAsLibrarianReturnsForbidden() throws Exception {
        String payload = """
                {
                  "fullName": "Jane Doe",
                  "email": "jane.doe@example.com",
                  "password": "SecurePassword123!",
                  "role": "STUDENT"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void createUserAsStudentReturnsForbidden() throws Exception {
        String payload = """
                {
                  "fullName": "Jane Doe",
                  "email": "jane.doe@example.com",
                  "password": "SecurePassword123!",
                  "role": "STUDENT"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());
    }

    @Test
    void createUserUnauthenticatedReturnsUnauthorized() throws Exception {
        String payload = """
                {
                  "fullName": "Jane Doe",
                  "email": "jane.doe@example.com",
                  "password": "SecurePassword123!",
                  "role": "STUDENT"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createUserWithInvalidPayloadReturnsBadRequest() throws Exception {
        String payload = """
                {
                  "fullName": "",
                  "email": "not-an-email",
                  "password": "short",
                  "role": null
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.validationErrors.fullName").exists())
                .andExpect(jsonPath("$.validationErrors.email").exists())
                .andExpect(jsonPath("$.validationErrors.password").exists())
                .andExpect(jsonPath("$.validationErrors.role").exists());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void createUserWithDuplicateEmailReturnsConflict() throws Exception {
        when(userService.createUser(any(CreateUserRequest.class)))
                .thenThrow(new DuplicateEmailException("A user with email 'jane.doe@example.com' already exists"));

        String payload = """
                {
                  "fullName": "Jane Doe",
                  "email": "jane.doe@example.com",
                  "password": "SecurePassword123!",
                  "role": "STUDENT"
                }
                """;

        mockMvc.perform(post("/api/users")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @WithMockUser(roles = "LIBRARIAN")
    void getUsersAsLibrarianReturnsOk() throws Exception {
        UserResponse user = new UserResponse(
                2L,
                "Sam Reader",
                "sam@example.com",
                UserRole.STUDENT,
                Instant.now(),
                Instant.now()
        );
        when(userService.getUsers(UserRole.STUDENT)).thenReturn(List.of(user));

        mockMvc.perform(get("/api/users").param("role", "STUDENT"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(2))
                .andExpect(jsonPath("$[0].role").value("STUDENT"));
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void getUsersAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(get("/api/users"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void getUserByIdWhenMissingReturnsNotFound() throws Exception {
        when(userService.getUserById(404L))
                .thenThrow(new ResourceNotFoundException("User not found with id: 404"));

        mockMvc.perform(get("/api/users/404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void resetPasswordAsAdminReturnsSuccessWithoutExposingPassword() throws Exception {
        doNothing().when(userService).resetPassword(eq(2L), any(ResetPasswordRequest.class));

        String payload = """
                {
                  "password": "NewStudentPass#2026"
                }
                """;

        mockMvc.perform(put("/api/users/2/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password reset successfully"))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.password").doesNotExist());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void resetPasswordWithInvalidPasswordReturnsBadRequest() throws Exception {
        String payload = """
                {
                  "password": "short"
                }
                """;

        mockMvc.perform(put("/api/users/2/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.validationErrors.password").exists());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void resetPasswordWhenUserMissingReturnsNotFound() throws Exception {
        doThrow(new ResourceNotFoundException("User not found with id: 999"))
                .when(userService).resetPassword(eq(999L), any(ResetPasswordRequest.class));

        String payload = """
                {
                  "password": "NewStudentPass#2026"
                }
                """;

        mockMvc.perform(put("/api/users/999/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404));
    }

    @Test
    void resetPasswordUnauthenticatedReturnsUnauthorized() throws Exception {
        String payload = """
                {
                  "password": "NewStudentPass#2026"
                }
                """;

        mockMvc.perform(put("/api/users/2/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(roles = "LIBRARIAN")
    void resetPasswordAsLibrarianReturnsForbidden() throws Exception {
        String payload = """
                {
                  "password": "NewStudentPass#2026"
                }
                """;

        mockMvc.perform(put("/api/users/2/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void resetPasswordAsStudentReturnsForbidden() throws Exception {
        String payload = """
                {
                  "password": "NewStudentPass#2026"
                }
                """;

        mockMvc.perform(put("/api/users/2/password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isForbidden());
    }
}
