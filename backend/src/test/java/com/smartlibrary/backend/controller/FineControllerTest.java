package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.FineResponse;
import com.smartlibrary.backend.dto.FineSummaryResponse;
import com.smartlibrary.backend.entity.FinePaymentStatus;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.FineService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(FineController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class FineControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private FineService fineService;

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void getAllFinesAsLibrarianReturnsOk() throws Exception {
        when(fineService.getAllFines()).thenReturn(List.of(sampleFine(100L, FinePaymentStatus.UNPAID)));

        mockMvc.perform(get("/api/fines"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].borrowingId").value(100))
                .andExpect(jsonPath("$[0].overdueDays").value(4))
                .andExpect(jsonPath("$[0].fineAmount").value(20.0))
                .andExpect(jsonPath("$[0].paymentStatus").value("UNPAID"));
    }

    @Test
    @WithMockUser(username = "rahul@student.com", roles = "STUDENT")
    void getAllFinesAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(get("/api/fines"))
                .andExpect(status().isForbidden());
    }

    @Test
    void getAllFinesUnauthenticatedReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/fines"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "rahul@student.com", roles = "STUDENT")
    void studentCanViewOwnFinesAndIsDeniedOtherStudentsFines() throws Exception {
        when(fineService.getStudentFines(2L, "rahul@student.com", false))
                .thenReturn(List.of(sampleFine(100L, FinePaymentStatus.UNPAID)));
        when(fineService.getStudentFines(3L, "rahul@student.com", false))
                .thenThrow(new AccessDeniedException("Students can only view their own fine records"));

        mockMvc.perform(get("/api/fines/student/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].studentId").value(2));

        mockMvc.perform(get("/api/fines/student/3"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void getFineSummaryAsAdminReturnsOk() throws Exception {
        when(fineService.getFineSummary()).thenReturn(new FineSummaryResponse(
                new BigDecimal("5.00"), 2L, 1L, 1L,
                new BigDecimal("35.00"), new BigDecimal("20.00"), new BigDecimal("15.00")
        ));

        mockMvc.perform(get("/api/fines/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.dailyFineRate").value(5.0))
                .andExpect(jsonPath("$.totalFineAmount").value(35.0))
                .andExpect(jsonPath("$.unpaidCount").value(1));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void getFineSummaryAsLibrarianReturnsForbidden() throws Exception {
        mockMvc.perform(get("/api/fines/summary"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "rahul@student.com", roles = "STUDENT")
    void getFineSummaryAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(get("/api/fines/summary"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void markFineAsPaidAsLibrarianReturnsPaid() throws Exception {
        when(fineService.markFineAsPaid(100L)).thenReturn(sampleFine(100L, FinePaymentStatus.PAID));

        mockMvc.perform(put("/api/fines/100/pay"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentStatus").value("PAID"));
    }

    @Test
    @WithMockUser(username = "rahul@student.com", roles = "STUDENT")
    void markFineAsPaidAsStudentReturnsForbidden() throws Exception {
        mockMvc.perform(put("/api/fines/100/pay"))
                .andExpect(status().isForbidden());
    }

    private FineResponse sampleFine(Long borrowingId, FinePaymentStatus status) {
        return new FineResponse(
                borrowingId,
                2L,
                "Rahul Sharma",
                "rahul@student.com",
                30L,
                "Clean Code",
                "978-0132350884",
                LocalDate.now().minusDays(20),
                LocalDate.now().minusDays(6),
                LocalDate.now().minusDays(2),
                4L,
                new BigDecimal("20.00"),
                status,
                Instant.now()
        );
    }
}
