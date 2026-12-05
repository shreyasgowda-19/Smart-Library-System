package com.smartlibrary.backend.service;

import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.exception.PaymentGatewayException;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpRazorpayGatewayClientTest {

    private static final String TEST_KEY_ID = "rzp_test_client_key";
    private static final String TEST_KEY_SECRET = "super_secret_gateway_test_value";

    private HttpServer server;
    private RazorpayProperties properties;
    private HttpRazorpayGatewayClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();

        properties = new RazorpayProperties();
        properties.setKeyId(TEST_KEY_ID);
        properties.setKeySecret(TEST_KEY_SECRET);
        properties.setApiBaseUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/v1");
        properties.setTestModeOnly(true);

        client = new HttpRazorpayGatewayClient(properties);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void createOrderSendsBasicAuthAndPaymentCaptureAndParsesResponse() {
        AtomicReference<String> capturedAuth = new AtomicReference<>();
        AtomicReference<String> capturedBody = new AtomicReference<>();

        server.createContext("/v1/orders", exchange -> {
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            capturedBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, 200, "application/json", """
                    {
                      "id": "order_wire_100",
                      "amount": 1500,
                      "currency": "INR",
                      "receipt": "lib_br_100_1",
                      "status": "created"
                    }
                    """);
        });

        RazorpayGatewayClient.RazorpayGatewayOrder order = client.createOrder(
                1500L, "INR", "lib_br_100_1", 100L, 20L
        );

        String expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString((TEST_KEY_ID + ":" + TEST_KEY_SECRET).getBytes(StandardCharsets.UTF_8));
        assertEquals(expectedAuth, capturedAuth.get());
        assertTrue(capturedBody.get().contains("\"amount\":1500"));
        assertTrue(capturedBody.get().contains("\"currency\":\"INR\""));
        assertTrue(capturedBody.get().contains("\"payment_capture\":1"));
        assertEquals("order_wire_100", order.id());
        assertEquals(1500L, order.amountPaise());
        assertEquals("INR", order.currency());
    }

    @Test
    void fetchPaymentMapsSnakeCaseOrderIdFieldAccurately() {
        AtomicReference<String> capturedAuth = new AtomicReference<>();

        server.createContext("/v1/payments/pay_wire_999", exchange -> {
            capturedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            respond(exchange, 200, "application/json", """
                    {
                      "id": "pay_wire_999",
                      "order_id": "order_wire_100",
                      "amount": 1500,
                      "currency": "INR",
                      "status": "captured",
                      "method": "upi"
                    }
                    """);
        });

        RazorpayGatewayClient.RazorpayGatewayPayment payment = client.fetchPayment("pay_wire_999");

        String expectedAuth = "Basic " + Base64.getEncoder()
                .encodeToString((TEST_KEY_ID + ":" + TEST_KEY_SECRET).getBytes(StandardCharsets.UTF_8));
        assertEquals(expectedAuth, capturedAuth.get());
        assertEquals("pay_wire_999", payment.id());
        assertEquals("order_wire_100", payment.orderId());
        assertEquals(1500L, payment.amountPaise());
        assertEquals("INR", payment.currency());
        assertEquals("captured", payment.status());
        assertEquals("upi", payment.method());
    }

    @Test
    void mapsHttp4xxAnd5xxErrorsSafelyWithoutLeakingCredentialsOrRawBody() {
        server.createContext("/v1/orders", exchange ->
                respond(exchange, 401, "application/json", "{\"error\":{\"description\":\"secret_raw_leak\"}}"));
        server.createContext("/v1/payments/pay_500", exchange ->
                respond(exchange, 502, "text/plain", "Upstream secret_raw_leak_502"));

        PaymentGatewayException clientErr = assertThrows(PaymentGatewayException.class,
                () -> client.createOrder(1500L, "INR", "rcpt", 1L, 2L));
        assertFalse(clientErr.getMessage().contains(TEST_KEY_SECRET));
        assertFalse(clientErr.getMessage().contains(TEST_KEY_ID));
        assertFalse(clientErr.getMessage().contains("secret_raw_leak"));

        PaymentGatewayException serverErr = assertThrows(PaymentGatewayException.class,
                () -> client.fetchPayment("pay_500"));
        assertFalse(serverErr.getMessage().contains(TEST_KEY_SECRET));
        assertFalse(serverErr.getMessage().contains(TEST_KEY_ID));
        assertFalse(serverErr.getMessage().contains("secret_raw_leak_502"));
    }

    @Test
    void mapsMalformedJsonPayloadSafelyToPaymentGatewayException() {
        server.createContext("/v1/orders", exchange ->
                respond(exchange, 200, "application/json", "{not-valid-json-sensitive_payload"));
        server.createContext("/v1/payments/pay_bad_json", exchange ->
                respond(exchange, 200, "text/html", "<html>sensitive_html_error</html>"));

        PaymentGatewayException orderMalformed = assertThrows(PaymentGatewayException.class,
                () -> client.createOrder(1500L, "INR", "rcpt", 1L, 2L));
        assertFalse(orderMalformed.getMessage().contains("sensitive_payload"));
        assertFalse(orderMalformed.getMessage().contains(TEST_KEY_SECRET));

        PaymentGatewayException paymentMalformed = assertThrows(PaymentGatewayException.class,
                () -> client.fetchPayment("pay_bad_json"));
        assertFalse(paymentMalformed.getMessage().contains("sensitive_html_error"));
        assertFalse(paymentMalformed.getMessage().contains(TEST_KEY_SECRET));
    }

    private void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
