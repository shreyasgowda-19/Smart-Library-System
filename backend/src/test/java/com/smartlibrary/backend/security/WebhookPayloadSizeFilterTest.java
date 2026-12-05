package com.smartlibrary.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletInputStream;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

class WebhookPayloadSizeFilterTest {

    private final WebhookPayloadSizeFilter filter = new WebhookPayloadSizeFilter(65_536);

    @Test
    void rejectsDeclaredOversizedContentLengthBeforeReadingStream() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/payments/razorpay/webhook");
        request.addHeader("Content-Length", "70000");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(413);
        verifyNoInteractions(chain);
    }

    @Test
    void acceptsExact65536BytesAndPreservesRawBytesForHmac() throws Exception {
        byte[] exactLimit = new byte[65_536];
        Arrays.fill(exactLimit, (byte) 'a');
        exactLimit[0] = '{';
        exactLimit[exactLimit.length - 1] = '}';

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/payments/razorpay/webhook");
        request.setContent(exactLimit);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<byte[]> captured = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> captured.set(req.getInputStream().readAllBytes()));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(captured.get()).isEqualTo(exactLimit);
    }

    @Test
    void rejectsChunkedStreamExceeding65536BytesAndNeverOverwritesCommittedResponse() throws Exception {
        byte[] oversized = new byte[65_537];
        MockHttpServletRequest request = unknownLengthRequest(oversized);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> req.getInputStream().readAllBytes());

        assertThat(response.getStatus()).isEqualTo(413);
        assertThat(response.getContentAsString()).contains("65536");
    }

    @Test
    void repeatedGetInputStreamReturnsSameCachedStreamAndPreservesCounter() throws Exception {
        byte[] oversized = new byte[70_000];
        MockHttpServletRequest request = unknownLengthRequest(oversized);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            ServletInputStream first = req.getInputStream();
            ServletInputStream second = req.getInputStream();
            assertThat(second).isSameAs(first);

            byte[] half = new byte[40_000];
            assertThat(first.read(half)).isEqualTo(40_000);
            second.readAllBytes();
        });

        assertThat(response.getStatus()).isEqualTo(413);
    }

    @Test
    void getReaderCannotBypassSizeLimit() throws Exception {
        byte[] oversized = "x".repeat(65_537).getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = unknownLengthRequest(oversized);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            BufferedReader reader = req.getReader();
            char[] buf = new char[8192];
            while (reader.read(buf) != -1) {
                // Drain until filter limit trips.
            }
        });

        assertThat(response.getStatus()).isEqualTo(413);
    }

    @Test
    void asyncReadListenerIsRejectedToPreventBypass() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/payments/razorpay/webhook");
        request.setContent("{}".getBytes(StandardCharsets.UTF_8));
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) ->
                assertThatThrownBy(() -> req.getInputStream().setReadListener(mock(ReadListener.class)))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    void preservesExactRawBytesWithoutDecodingOrReencoding() throws Exception {
        byte[] exactRaw = "  {\"id\":\"evt_1\",\"event\":\"payment.captured\",\n  \"amount\":1500}  "
                .getBytes(StandardCharsets.UTF_8);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/payments/razorpay/webhook");
        request.setContent(exactRaw);
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<byte[]> capturedBytes = new AtomicReference<>();

        filter.doFilter(request, response, (req, res) -> capturedBytes.set(req.getInputStream().readAllBytes()));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(capturedBytes.get()).isEqualTo(exactRaw);
    }

    @Test
    void doesNotOverwriteAlreadyCommittedResponse() throws Exception {
        byte[] oversized = new byte[70_000];
        MockHttpServletRequest request = unknownLengthRequest(oversized);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            response.setStatus(400);
            res.getWriter().write("{\"committed\":true}");
            res.flushBuffer();
            req.getInputStream().readAllBytes();
        });

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).isEqualTo("{\"committed\":true}");
    }

    private MockHttpServletRequest unknownLengthRequest(byte[] body) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/payments/razorpay/webhook") {
            @Override
            public long getContentLengthLong() {
                return -1L;
            }
        };
        request.setContent(body);
        return request;
    }
}
