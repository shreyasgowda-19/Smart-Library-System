package com.smartlibrary.backend.controller;

import com.smartlibrary.backend.config.CorsConfig;
import com.smartlibrary.backend.dto.PaymentTransactionResponse;
import com.smartlibrary.backend.dto.RazorpayOrderResponse;
import com.smartlibrary.backend.dto.VerifyRazorpayPaymentRequest;
import com.smartlibrary.backend.dto.WebhookAckResponse;
import com.smartlibrary.backend.entity.PaymentProvider;
import com.smartlibrary.backend.entity.PaymentTransactionStatus;
import com.smartlibrary.backend.exception.GlobalExceptionHandler;
import com.smartlibrary.backend.exception.InvalidPaymentVerificationException;
import com.smartlibrary.backend.exception.InvalidWebhookSignatureException;
import com.smartlibrary.backend.exception.PayloadTooLargeException;
import com.smartlibrary.backend.exception.PaymentConfigurationException;
import com.smartlibrary.backend.exception.PaymentGatewayException;
import com.smartlibrary.backend.security.SecurityConfig;
import com.smartlibrary.backend.service.OnlinePaymentService;
import com.smartlibrary.backend.service.RazorpayWebhookIngestionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.Instant;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(PaymentController.class)
@Import({SecurityConfig.class, CorsConfig.class, GlobalExceptionHandler.class})
class PaymentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private OnlinePaymentService onlinePaymentService;

    @MockitoBean
    private RazorpayWebhookIngestionService webhookIngestionService;

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCanCreateRazorpayOrderAndOnlyPublicFieldsReturned() throws Exception {
        RazorpayOrderResponse orderResponse = new RazorpayOrderResponse(
                500L,
                100L,
                "order_test_100",
                "rzp_test_public_key",
                1500L,
                new BigDecimal("15.00"),
                "INR",
                "Rahul Sharma",
                "student@library.org",
                "Clean Code",
                PaymentTransactionStatus.CREATED
        );
        when(onlinePaymentService.createRazorpayOrder(100L, "student@library.org")).thenReturn(orderResponse);

        mockMvc.perform(post("/api/payments/razorpay/order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"borrowingId\":100}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.razorpayOrderId").value("order_test_100"))
                .andExpect(jsonPath("$.keyId").value("rzp_test_public_key"))
                .andExpect(jsonPath("$.amountPaise").value(1500))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.keySecret").doesNotExist());
    }

    @Test
    @WithMockUser(username = "librarian@library.org", roles = "LIBRARIAN")
    void nonStudentCannotCreateRazorpayOrderOrVerify() throws Exception {
        mockMvc.perform(post("/api/payments/razorpay/order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"borrowingId\":100}"))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/payments/razorpay/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "borrowingId": 100,
                                  "razorpayOrderId": "order_test_100",
                                  "razorpayPaymentId": "pay_test_999",
                                  "razorpaySignature": "abc123"
                                }
                                """))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@library.org", roles = "ADMIN")
    void adminCannotCreateRazorpayOrderAsStudentEndpoint() throws Exception {
        mockMvc.perform(post("/api/payments/razorpay/order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"borrowingId\":100}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unauthenticatedRequestsReturnUnauthorized() throws Exception {
        mockMvc.perform(post("/api/payments/razorpay/order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"borrowingId\":100}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/payments/razorpay/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "borrowingId": 100,
                                  "razorpayOrderId": "order_test_100",
                                  "razorpayPaymentId": "pay_test_999",
                                  "razorpaySignature": "abc123"
                                }
                                """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void studentCanVerifyPaymentSuccessfully() throws Exception {
        PaymentTransactionResponse captured = new PaymentTransactionResponse(
                500L,
                100L,
                20L,
                "Rahul Sharma",
                "Clean Code",
                PaymentProvider.RAZORPAY,
                "order_test_100",
                "pay_test_999",
                1500L,
                new BigDecimal("15.00"),
                "INR",
                "upi",
                PaymentTransactionStatus.CAPTURED,
                null,
                Instant.now(),
                Instant.now()
        );
        when(onlinePaymentService.verifyRazorpayPayment(any(VerifyRazorpayPaymentRequest.class), eq("student@library.org")))
                .thenReturn(captured);

        mockMvc.perform(post("/api/payments/razorpay/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "borrowingId": 100,
                                  "razorpayOrderId": "order_test_100",
                                  "razorpayPaymentId": "pay_test_999",
                                  "razorpaySignature": "valid_sig"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTURED"))
                .andExpect(jsonPath("$.razorpayPaymentId").value("pay_test_999"))
                .andExpect(jsonPath("$.paymentMethod").value("upi"));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void invalidVerificationReturnsBadRequest() throws Exception {
        when(onlinePaymentService.verifyRazorpayPayment(any(VerifyRazorpayPaymentRequest.class), eq("student@library.org")))
                .thenThrow(new InvalidPaymentVerificationException("Invalid Razorpay payment signature"));

        mockMvc.perform(post("/api/payments/razorpay/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "borrowingId": 100,
                                  "razorpayOrderId": "order_test_100",
                                  "razorpayPaymentId": "pay_test_999",
                                  "razorpaySignature": "tampered_sig"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Invalid Razorpay payment signature"));
    }

    @Test
    @WithMockUser(username = "other@library.org", roles = "STUDENT")
    void differentStudentDeniedReturnsForbidden() throws Exception {
        when(onlinePaymentService.verifyRazorpayPayment(any(VerifyRazorpayPaymentRequest.class), eq("other@library.org")))
                .thenThrow(new AccessDeniedException("Students can only pay fines for their own borrowing records"));

        mockMvc.perform(post("/api/payments/razorpay/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "borrowingId": 100,
                                  "razorpayOrderId": "order_test_100",
                                  "razorpayPaymentId": "pay_test_999",
                                  "razorpaySignature": "valid_sig"
                                }
                                """))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void gatewayFailureAndConfigurationErrorsMapSafely() throws Exception {
        when(onlinePaymentService.createRazorpayOrder(100L, "student@library.org"))
                .thenThrow(new PaymentGatewayException("Invalid response received from Razorpay payment gateway"));

        mockMvc.perform(post("/api/payments/razorpay/order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"borrowingId\":100}"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.status").value(502))
                .andExpect(jsonPath("$.message").value("Invalid response received from Razorpay payment gateway"));

        when(onlinePaymentService.createRazorpayOrder(101L, "student@library.org"))
                .thenThrow(new PaymentConfigurationException("Razorpay online payment is not configured on the backend"));

        mockMvc.perform(post("/api/payments/razorpay/order")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"borrowingId\":101}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }

    @Test
    @WithMockUser(username = "student@library.org", roles = "STUDENT")
    void blankVerificationPayloadReturnsValidationBadRequest() throws Exception {
        mockMvc.perform(post("/api/payments/razorpay/verify")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "borrowingId": 100,
                                  "razorpayOrderId": "",
                                  "razorpayPaymentId": "pay_test_999",
                                  "razorpaySignature": "sig"
                                }
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.validationErrors.razorpayOrderId").isNotEmpty());
    }

    @Test
    void unauthenticatedWebhookCallWithValidSignatureIsAcceptedPromptly() throws Exception {
        byte[] raw = "{\"event\":\"payment.captured\"}".getBytes();
        when(webhookIngestionService.ingestWebhook(eq(raw), eq("valid_sig"), eq("evt_100")))
                .thenReturn(new WebhookAckResponse("evt_100", false, "ACCEPTED"));

        mockMvc.perform(post("/api/payments/razorpay/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "valid_sig")
                        .header("X-Razorpay-Event-Id", "evt_100")
                        .content(raw))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value("evt_100"))
                .andExpect(jsonPath("$.duplicate").value(false))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }

    @Test
    void invalidWebhookSignatureReturnsUnauthorizedAndOversizedReturns413() throws Exception {
        byte[] raw = "{\"event\":\"payment.captured\"}".getBytes();
        when(webhookIngestionService.ingestWebhook(eq(raw), eq("bad_sig"), eq("evt_101")))
                .thenThrow(new InvalidWebhookSignatureException("Invalid Razorpay webhook signature"));

        mockMvc.perform(post("/api/payments/razorpay/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "bad_sig")
                        .header("X-Razorpay-Event-Id", "evt_101")
                        .content(raw))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401));

        byte[] large = new byte[65_537];

        mockMvc.perform(post("/api/payments/razorpay/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "sig")
                        .header("X-Razorpay-Event-Id", "evt_102")
                        .content(large))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413));

        verify(webhookIngestionService).ingestWebhook(eq(raw), eq("bad_sig"), eq("evt_101"));
    }

    @Test
    void oversizedWebhookPayloadRejectedAtHttpBoundaryWithoutInvokingService() throws Exception {
        byte[] large = new byte[70_000];

        mockMvc.perform(post("/api/payments/razorpay/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "sig")
                        .header("X-Razorpay-Event-Id", "evt_oversized")
                        .content(large))
                .andExpect(status().isContentTooLarge())
                .andExpect(jsonPath("$.status").value(413));

        verifyNoInteractions(webhookIngestionService);
    }

    @Test
    void exact65536ByteWebhookPayloadPassesHttpFilterWithExactBytes() throws Exception {
        byte[] exactLimit = new byte[65_536];
        java.util.Arrays.fill(exactLimit, (byte) ' ');
        byte[] jsonPrefix = "{\"event\":\"payment.captured\"}".getBytes();
        System.arraycopy(jsonPrefix, 0, exactLimit, 0, jsonPrefix.length);

        when(webhookIngestionService.ingestWebhook(eq(exactLimit), eq("sig_exact"), eq("evt_exact")))
                .thenReturn(new WebhookAckResponse("evt_exact", false, "ACCEPTED"));

        mockMvc.perform(post("/api/payments/razorpay/webhook")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header("X-Razorpay-Signature", "sig_exact")
                        .header("X-Razorpay-Event-Id", "evt_exact")
                        .content(exactLimit))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eventId").value("evt_exact"))
                .andExpect(jsonPath("$.status").value("ACCEPTED"));
    }
}
