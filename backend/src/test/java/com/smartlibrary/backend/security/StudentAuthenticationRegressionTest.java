package com.smartlibrary.backend.security;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.controller.BookController;
import com.smartlibrary.backend.dto.BookResponse;
import com.smartlibrary.backend.entity.User;
import com.smartlibrary.backend.entity.UserRole;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.repository.UserRepository;
import com.smartlibrary.backend.service.BookService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end Spring Security HTTP Basic regression tests for STUDENT authentication.
 */
@WebMvcTest(BookController.class)
@Import({
        SecurityConfig.class,
        CorsConfig.class,
        CustomUserDetailsService.class,
        GlobalExceptionHandler.class
})
class StudentAuthenticationRegressionTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @MockitoBean
    private UserRepository userRepository;

    @MockitoBean
    private BookService bookService;

    @Test
    void studentAuthenticatesWithHttpBasicUsingBcryptEncodedPassword() throws Exception {
        String rawPassword = "StudentPass#2026";
        User student = new User(
                "Rahul Sharma",
                "rahul@student.com",
                passwordEncoder.encode(rawPassword),
                UserRole.STUDENT
        );
        student.setId(2L);

        when(userRepository.findByEmailIgnoreCase("rahul@student.com")).thenReturn(Optional.of(student));
        when(bookService.getAllBooks()).thenReturn(List.of(new BookResponse(
                1L, "Clean Code", "Robert C. Martin", "978-0132350884",
                "Prentice Hall", "Software", 5, 5, Instant.now(), Instant.now()
        )));

        mockMvc.perform(get("/api/books")
                        .with(httpBasic("rahul@student.com", rawPassword)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Clean Code"));

        // Verify role mapping (ROLE_STUDENT) authorizes read but forbids staff-only write with 403 (not 401)
        mockMvc.perform(post("/api/books")
                        .with(httpBasic("rahul@student.com", rawPassword)))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentAuthenticatesWithCaseInsensitiveAndTrimmedEmail() throws Exception {
        String rawPassword = "StudentPass#2026";
        User student = new User(
                "Rahul Sharma",
                "rahul@student.com",
                passwordEncoder.encode(rawPassword),
                UserRole.STUDENT
        );
        student.setId(2L);

        when(userRepository.findByEmailIgnoreCase("rahul@student.com")).thenReturn(Optional.of(student));
        when(bookService.getAllBooks()).thenReturn(List.of());

        mockMvc.perform(get("/api/books")
                        .with(httpBasic("  Rahul@Student.COM ", rawPassword)))
                .andExpect(status().isOk());
    }

    @Test
    void studentWithWrongPasswordReceivesUnauthorized() throws Exception {
        User student = new User(
                "Rahul Sharma",
                "rahul@student.com",
                passwordEncoder.encode("StudentPass#2026"),
                UserRole.STUDENT
        );
        student.setId(2L);

        when(userRepository.findByEmailIgnoreCase("rahul@student.com")).thenReturn(Optional.of(student));

        mockMvc.perform(get("/api/books")
                        .with(httpBasic("rahul@student.com", "WrongPassword")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studentWithNonBcryptStoredPasswordReceivesUnauthorized() throws Exception {
        User studentWithPlainPassword = new User(
                "Rahul Sharma",
                "rahul@student.com",
                "plain-text-password",
                UserRole.STUDENT
        );
        studentWithPlainPassword.setId(2L);

        when(userRepository.findByEmailIgnoreCase("rahul@student.com"))
                .thenReturn(Optional.of(studentWithPlainPassword));

        mockMvc.perform(get("/api/books")
                        .with(httpBasic("rahul@student.com", "plain-text-password")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studentAuthenticatesWithUsnUsingCanonicalEmailPrincipal() throws Exception {
        String rawPassword = "SyntheticTestPass#2026";
        User student = new User(
                "Test Student One",
                "student1@example.com",
                passwordEncoder.encode(rawPassword),
                UserRole.STUDENT
        );
        student.setId(15L);
        student.setUsn("4GH00CS001");
        student.setUsnProvisional(true);
        student.setMustChangePassword(false);

        when(userRepository.findByEmailIgnoreCase("4gh00cs001")).thenReturn(Optional.empty());
        when(userRepository.findByUsnIgnoreCase("4GH00CS001")).thenReturn(Optional.of(student));
        when(bookService.getAllBooks()).thenReturn(List.of());

        mockMvc.perform(get("/api/books")
                        .with(httpBasic("  4gh00cs001 ", rawPassword)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/books")
                        .with(httpBasic("4GH00CS001", rawPassword)))
                .andExpect(status().isForbidden());
    }

    @Test
    void studentWithMustChangePasswordTrueIsBlockedFromProtectedEndpoints() throws Exception {
        String rawPassword = "SyntheticTestPass#2026";
        User student = new User(
                "Test Student Two",
                "student2@example.com",
                passwordEncoder.encode(rawPassword),
                UserRole.STUDENT
        );
        student.setId(16L);
        student.setUsn("4GH00CS002");
        student.setMustChangePassword(true);

        when(userRepository.findByEmailIgnoreCase("4gh00cs002")).thenReturn(Optional.empty());
        when(userRepository.findByUsnIgnoreCase("4GH00CS002")).thenReturn(Optional.of(student));

        mockMvc.perform(get("/api/books")
                        .with(httpBasic("4GH00CS002", rawPassword)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.message")
                        .value("Password change required before accessing other library features"));
    }
}
