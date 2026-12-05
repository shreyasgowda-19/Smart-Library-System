package com.smartlibrary.backend.security;

import com.smartlibrary.backend.exception.PayloadTooLargeException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UnsupportedEncodingException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Enforces the 64 KB Razorpay webhook payload cap at the HTTP boundary before Spring buffers
 * the full request body, while preserving exact unmodified raw bytes for HMAC-SHA256 verification.
 */
@Component
public class WebhookPayloadSizeFilter extends OncePerRequestFilter {

    private static final String WEBHOOK_PATH = "/api/payments/razorpay/webhook";

    private final int maxPayloadBytes;

    public WebhookPayloadSizeFilter(
            @Value("${app.payments.razorpay.webhook-max-payload-bytes:65536}") int maxPayloadBytes
    ) {
        this.maxPayloadBytes = maxPayloadBytes > 0 ? maxPayloadBytes : 65_536;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.POST.matches(request.getMethod())
                || !(WEBHOOK_PATH.equals(request.getRequestURI()) || WEBHOOK_PATH.equals(request.getServletPath()));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        long declaredLength = resolveDeclaredContentLength(request);
        if (declaredLength > maxPayloadBytes) {
            writePayloadTooLargeResponse(request, response);
            return;
        }

        HttpServletRequest boundedRequest = new SizeBoundedRequestWrapper(request, maxPayloadBytes);
        try {
            filterChain.doFilter(boundedRequest, response);
        } catch (Throwable ex) {
            if (containsPayloadTooLarge(ex)) {
                if (!response.isCommitted()) {
                    writePayloadTooLargeResponse(request, response);
                }
                return;
            }
            if (ex instanceof ServletException servletEx) {
                throw servletEx;
            }
            if (ex instanceof IOException ioEx) {
                throw ioEx;
            }
            if (ex instanceof RuntimeException runtimeEx) {
                throw runtimeEx;
            }
            throw new ServletException(ex);
        }
    }

    private static long resolveDeclaredContentLength(HttpServletRequest request) {
        long length = request.getContentLengthLong();
        String header = request.getHeader("Content-Length");
        if (header != null && !header.trim().isEmpty()) {
            try {
                long parsedHeader = Long.parseLong(header.trim());
                if (parsedHeader > length) {
                    length = parsedHeader;
                }
            } catch (NumberFormatException ignored) {
                // Ignore malformed header here; bounded stream still caps bytes read.
            }
        }
        return length;
    }

    private boolean containsPayloadTooLarge(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof PayloadTooLargeException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private void writePayloadTooLargeResponse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        HttpStatus status = HttpStatus.CONTENT_TOO_LARGE;
        String escapedPath = escapeJson(request.getRequestURI());
        String message = "Webhook payload exceeds maximum allowed size of " + maxPayloadBytes + " bytes";
        String body = "{\"timestamp\":\"" + Instant.now()
                + "\",\"status\":" + status.value()
                + ",\"error\":\"" + escapeJson(status.getReasonPhrase())
                + "\",\"message\":\"" + escapeJson(message)
                + "\",\"path\":\"" + escapedPath
                + "\",\"validationErrors\":{}}";

        response.resetBuffer();
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(body);
        response.getWriter().flush();
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static final class SizeBoundedRequestWrapper extends HttpServletRequestWrapper {

        private final int maxBytes;
        private final AtomicLong totalBytesRead = new AtomicLong(0);
        private ServletInputStream cachedInputStream;
        private BufferedReader cachedReader;

        private SizeBoundedRequestWrapper(HttpServletRequest request, int maxBytes) {
            super(request);
            this.maxBytes = maxBytes;
        }

        @Override
        public synchronized ServletInputStream getInputStream() throws IOException {
            if (cachedInputStream == null) {
                cachedInputStream = new BoundedServletInputStream(
                        super.getInputStream(), maxBytes, totalBytesRead);
            }
            return cachedInputStream;
        }

        @Override
        public synchronized BufferedReader getReader() throws IOException {
            if (cachedReader == null) {
                Charset charset = resolveCharset();
                cachedReader = new BufferedReader(new InputStreamReader(getInputStream(), charset));
            }
            return cachedReader;
        }

        private Charset resolveCharset() throws UnsupportedEncodingException {
            String encoding = getCharacterEncoding();
            if (encoding == null || encoding.isBlank()) {
                return StandardCharsets.UTF_8;
            }
            try {
                return Charset.forName(encoding);
            } catch (IllegalArgumentException ex) {
                throw new UnsupportedEncodingException("Unsupported character encoding: " + encoding);
            }
        }
    }

    private static final class BoundedServletInputStream extends ServletInputStream {

        private final ServletInputStream delegate;
        private final int maxBytes;
        private final AtomicLong totalRead;

        private BoundedServletInputStream(
                ServletInputStream delegate,
                int maxBytes,
                AtomicLong totalRead
        ) {
            this.delegate = delegate;
            this.maxBytes = maxBytes;
            this.totalRead = totalRead;
        }

        @Override
        public int read() throws IOException {
            int value = delegate.read();
            if (value != -1) {
                incrementAndCheck(1);
            }
            return value;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int read = delegate.read(b, off, len);
            if (read > 0) {
                incrementAndCheck(read);
            }
            return read;
        }

        @Override
        public int readLine(byte[] b, int off, int len) throws IOException {
            int read = delegate.readLine(b, off, len);
            if (read > 0) {
                incrementAndCheck(read);
            }
            return read;
        }

        private void incrementAndCheck(int bytesRead) {
            if (totalRead.addAndGet(bytesRead) > maxBytes) {
                throw new PayloadTooLargeException(
                        "Webhook payload exceeds maximum allowed size of " + maxBytes + " bytes");
            }
        }

        @Override
        public boolean isFinished() {
            return delegate.isFinished();
        }

        @Override
        public boolean isReady() {
            return delegate.isReady();
        }

        @Override
        public void setReadListener(ReadListener readListener) {
            throw new UnsupportedOperationException(
                    "Asynchronous ReadListener is not supported for size-bounded webhook requests");
        }
    }
}
