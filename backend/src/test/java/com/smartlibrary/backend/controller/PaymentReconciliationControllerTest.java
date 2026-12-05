package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.PaymentReconciliationResponse;
import com.smartlibrary.backend.dto.ResolveReconciliationRequest;
import com.smartlibrary.backend.entity.ReconciliationReasonCode;
import com.smartlibrary.backend.entity.ReconciliationStatus;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.PaymentReconciliationService;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentReconciliationController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class PaymentReconciliationControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private PaymentReconciliationService paymentReconciliationService;

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void adminCanListAndResolveReconciliations() throws Exception {
        PaymentReconciliationResponse openItem = sampleResponse(ReconciliationStatus.OPEN, null);
        when(paymentReconciliationService.listReconciliations(List.of(ReconciliationStatus.OPEN)))
                .thenReturn(List.of(openItem));

        mockMvc.perform(get("/api/payments/reconciliations?status=OPEN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(77))
                .andExpect(jsonPath("$[0].status").value("OPEN"))
                .andExpect(jsonPath("$[0].reasonCode").value("DUPLICATE_PAYMENT_ON_ORDER"));

        PaymentReconciliationResponse resolvedItem = sampleResponse(
                ReconciliationStatus.MANUALLY_REPORTED_REFUND, "admin@library.org");
        when(paymentReconciliationService.resolveReconciliation(
                eq(77L), any(ResolveReconciliationRequest.class), eq("admin@library.org")))
                .thenReturn(resolvedItem);

        mockMvc.perform(put("/api/payments/reconciliations/77/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "status": "MANUALLY_REPORTED_REFUND",
                                  "manualReferenceId": "rfnd_test_123",
                                  "resolutionNotes": "Refund initiated manually in Razorpay dashboard"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("MANUALLY_REPORTED_REFUND"))
                .andExpect(jsonPath("$.resolvedByEmail").value("admin@library.org"));
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void librarianCannotAccessReconciliations() throws Exception {
        mockMvc.perform(get("/api/payments/reconciliations"))
                .andExpect(status().isForbidden());

        mockMvc.perform(put("/api/payments/reconciliations/77/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"UNDER_REVIEW\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCannotAccessReconciliations() throws Exception {
        mockMvc.perform(get("/api/payments/reconciliations"))
                .andExpect(status().isForbidden());
    }

    private PaymentReconciliationResponse sampleResponse(ReconciliationStatus status, String resolvedByEmail) {
        return new PaymentReconciliationResponse(
                77L, 10L, 20L, 100L, 500L,
                "order_test_100", "pay_test_200", 1500L, "INR",
                ReconciliationReasonCode.DUPLICATE_PAYMENT_ON_ORDER,
                "Duplicate capture detected",
                status,
                resolvedByEmail != null ? "[Ref: rfnd_test_123] Refund initiated" : null,
                resolvedByEmail != null ? 1L : null,
                resolvedByEmail != null ? "System Admin" : null,
                resolvedByEmail,
                resolvedByEmail != null ? Instant.now() : null,
                2L, "Rahul Sharma", "student@library.org", "Clean Code",
                Instant.now(), Instant.now()
        );
    }
}
