package com.smartlibrary.backend.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/**
 * Blocks authenticated users with {@code mustChangePassword=true} from accessing protected library
 * APIs until they complete their mandatory password change via {@code /api/auth/change-password}.
 */
public class PasswordChangeRequiredFilter extends OncePerRequestFilter {

    private static final String AUTH_ME_PATH = "/api/auth/me";
    private static final String AUTH_CHANGE_PASSWORD_PATH = "/api/auth/change-password";
    private static final String HEALTH_PATH = "/api/health";
    private static final String WEBHOOK_PATH = "/api/payments/razorpay/webhook";

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        if (isExemptRequest(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null
                && authentication.isAuthenticated()
                && authentication.getPrincipal() instanceof LibraryUserDetails userDetails
                && userDetails.isMustChangePassword()) {
            writeForbiddenResponse(request, response);
            return;
        }

        filterChain.doFilter(request, response);
    }

    private boolean isExemptRequest(HttpServletRequest request) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        String path = resolvePath(request);
        if (HttpMethod.GET.matches(request.getMethod()) && (AUTH_ME_PATH.equals(path) || HEALTH_PATH.equals(path))) {
            return true;
        }
        if (HttpMethod.POST.matches(request.getMethod())
                && (AUTH_CHANGE_PASSWORD_PATH.equals(path) || WEBHOOK_PATH.equals(path))) {
            return true;
        }
        return false;
    }

    private static String resolvePath(HttpServletRequest request) {
        String servletPath = request.getServletPath();
        if (servletPath != null && !servletPath.isEmpty()) {
            return servletPath;
        }
        String uri = request.getRequestURI();
        return uri != null ? uri : "";
    }

    private void writeForbiddenResponse(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (response.isCommitted()) {
            return;
        }
        HttpStatus status = HttpStatus.FORBIDDEN;
        String body = "{\"timestamp\":\"" + Instant.now()
                + "\",\"status\":" + status.value()
                + ",\"error\":\"" + status.getReasonPhrase()
                + "\",\"message\":\"Password change required before accessing other library features\""
                + ",\"path\":\"" + escapeJson(resolvePath(request))
                + "\",\"validationErrors\":{}}";

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(body);
    }

    private static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
