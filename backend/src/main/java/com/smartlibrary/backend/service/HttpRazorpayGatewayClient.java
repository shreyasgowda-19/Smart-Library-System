package com.smartlibrary.backend.service;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.smartlibrary.backend.config.RazorpayProperties;
import com.smartlibrary.backend.exception.PaymentConfigurationException;
import com.smartlibrary.backend.exception.PaymentGatewayException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.HttpMessageConversionException;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;

/**
 * Java 21 + Spring RestClient implementation of {@link RazorpayGatewayClient}.
 */
@Component
public class HttpRazorpayGatewayClient implements RazorpayGatewayClient {

    private static final Logger log = LoggerFactory.getLogger(HttpRazorpayGatewayClient.class);

    private final RazorpayProperties razorpayProperties;
    private final RestClient restClient;

    public HttpRazorpayGatewayClient(RazorpayProperties razorpayProperties) {
        this.razorpayProperties = razorpayProperties;
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofSeconds(15));
        this.restClient = RestClient.builder()
                .requestFactory(requestFactory)
                .build();
    }

    @Override
    public RazorpayGatewayOrder createOrder(
            long amountPaise,
            String currency,
            String receipt,
            Long borrowingId,
            Long studentId
    ) {
        ensureConfigured();
        String url = normalizedBaseUrl() + "/orders";

        Map<String, Object> payload = Map.of(
                "amount", amountPaise,
                "currency", currency,
                "receipt", receipt,
                "payment_capture", 1,
                "notes", Map.of(
                        "borrowingId", String.valueOf(borrowingId),
                        "studentId", String.valueOf(studentId)
                )
        );

        try {
            RazorpayOrderApiResponse apiResponse = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", basicAuthHeader())
                    .body(payload)
                    .retrieve()
                    .body(RazorpayOrderApiResponse.class);

            if (apiResponse == null || apiResponse.id() == null || apiResponse.id().isBlank()) {
                throw new PaymentGatewayException("Razorpay returned an empty order response");
            }
            return new RazorpayGatewayOrder(
                    apiResponse.id(),
                    apiResponse.amount(),
                    apiResponse.currency(),
                    apiResponse.receipt(),
                    apiResponse.status()
            );
        } catch (RestClientResponseException ex) {
            log.warn("Razorpay order creation failed with HTTP status {}", ex.getStatusCode().value());
            throw new PaymentGatewayException("Unable to create Razorpay payment order");
        } catch (HttpMessageConversionException ex) {
            log.warn("Razorpay order creation returned malformed response payload");
            throw new PaymentGatewayException("Invalid response received from Razorpay payment gateway");
        } catch (RestClientException ex) {
            log.warn("Razorpay order creation failed due to communication error: {}", ex.getClass().getSimpleName());
            throw new PaymentGatewayException("Unable to reach Razorpay payment gateway");
        }
    }

    @Override
    public RazorpayGatewayPayment fetchPayment(String razorpayPaymentId) {
        ensureConfigured();
        String url = normalizedBaseUrl() + "/payments/{paymentId}";

        try {
            RazorpayPaymentApiResponse apiResponse = restClient.get()
                    .uri(url, razorpayPaymentId)
                    .accept(MediaType.APPLICATION_JSON)
                    .header("Authorization", basicAuthHeader())
                    .retrieve()
                    .body(RazorpayPaymentApiResponse.class);

            if (apiResponse == null || apiResponse.id() == null || apiResponse.id().isBlank()) {
                throw new PaymentGatewayException("Razorpay returned an empty payment verification response");
            }
            return new RazorpayGatewayPayment(
                    apiResponse.id(),
                    apiResponse.orderId(),
                    apiResponse.amount(),
                    apiResponse.currency(),
                    apiResponse.status(),
                    apiResponse.method()
            );
        } catch (RestClientResponseException ex) {
            log.warn("Razorpay payment fetch failed with HTTP status {}", ex.getStatusCode().value());
            throw new PaymentGatewayException("Unable to verify payment status with Razorpay");
        } catch (HttpMessageConversionException ex) {
            log.warn("Razorpay payment fetch returned malformed response payload");
            throw new PaymentGatewayException("Invalid response received from Razorpay payment gateway");
        } catch (RestClientException ex) {
            log.warn("Razorpay payment fetch failed due to communication error: {}", ex.getClass().getSimpleName());
            throw new PaymentGatewayException("Unable to reach Razorpay payment gateway");
        }
    }

    private void ensureConfigured() {
        if (!razorpayProperties.isConfigured()) {
            throw new PaymentConfigurationException("Razorpay online payment is not configured on the backend");
        }
        if (razorpayProperties.isTestModeOnly() && !razorpayProperties.isTestKey()) {
            throw new PaymentConfigurationException("Razorpay must be configured with a Test Mode key (rzp_test_)");
        }
    }

    private String normalizedBaseUrl() {
        String baseUrl = razorpayProperties.getApiBaseUrl();
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private String basicAuthHeader() {
        String raw = razorpayProperties.getKeyId() + ":" + razorpayProperties.getKeySecret();
        return "Basic " + Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RazorpayOrderApiResponse(
            String id,
            Long amount,
            String currency,
            String receipt,
            String status
    ) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RazorpayPaymentApiResponse(
            String id,
            @JsonProperty("order_id") String orderId,
            Long amount,
            String currency,
            String status,
            String method
    ) {
    }
}
