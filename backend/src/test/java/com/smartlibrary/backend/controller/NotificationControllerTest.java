package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.NotificationRunResponse;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.NotificationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(NotificationController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class NotificationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private NotificationService notificationService;

    @Test
    @WithMockUser(roles = "ADMIN")
    void triggerNotificationsAsAdminReturnsOk() throws Exception {
        when(notificationService.processDueAndOverdueNotifications())
                .thenReturn(new NotificationRunResponse(true, 1, 2, 0));

        mockMvc.perform(post("/api/notifications/trigger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.smtpConfigured").value(true))
                .andExpect(jsonPath("$.dueSoonRemindersSent").value(1))
                .andExpect(jsonPath("$.overdueNoticesSent").value(2));
    }

    @Test
    @WithMockUser(roles = "LIBRARIAN")
    void triggerNotificationsAsLibrarianReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/notifications/trigger"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "STUDENT")
    void triggerNotificationsAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(post("/api/notifications/trigger"))
                .andExpect(status().isForbidden());
    }

    @Test
    void triggerNotificationsUnauthenticatedReturnsUnauthorized() throws Exception {
        mockMvc.perform(post("/api/notifications/trigger"))
                .andExpect(status().isUnauthorized());
    }
}
