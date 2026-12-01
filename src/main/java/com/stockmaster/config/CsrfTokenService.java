package com.stockmaster.config;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Generates, rotates, and constant-time validates per-session CSRF tokens.
 */
@Service
public class CsrfTokenService {

    public static final String SESSION_CSRF_TOKEN_KEY = "STOCKMASTER_CSRF_TOKEN";
    public static final String CSRF_PARAM_NAME = "_csrf";
    public static final String CSRF_HEADER_NAME = "X-CSRF-TOKEN";
    public static final String REQUEST_ATTR_CSRF = "_csrf";

    private final SecureRandom secureRandom = new SecureRandom();

    /**
     * Immutable view exposed to templates via request attribute `_csrf`.
     */
    public static class CsrfTokenView {
        private final String parameterName;
        private final String headerName;
        private final String token;

        public CsrfTokenView(String parameterName, String headerName, String token) {
            this.parameterName = parameterName;
            this.headerName = headerName;
            this.token = token;
        }

        public String getParameterName() {
            return parameterName;
        }

        public String getHeaderName() {
            return headerName;
        }

        public String getToken() {
            return token;
        }
    }

    public String getOrCreateToken(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object existing = session.getAttribute(SESSION_CSRF_TOKEN_KEY);
        if (existing instanceof String token && !token.isBlank()) {
            return token;
        }
        return rotateToken(session);
    }

    public String rotateToken(HttpSession session) {
        if (session == null) {
            return null;
        }
        byte[] bytes = new byte[32];
        secureRandom.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        session.setAttribute(SESSION_CSRF_TOKEN_KEY, token);
        return token;
    }

    public boolean isValid(HttpSession session, String submittedToken) {
        if (session == null || submittedToken == null || submittedToken.isBlank()) {
            return false;
        }
        Object storedObj = session.getAttribute(SESSION_CSRF_TOKEN_KEY);
        if (!(storedObj instanceof String expectedToken) || expectedToken.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expectedToken.getBytes(StandardCharsets.UTF_8),
                submittedToken.getBytes(StandardCharsets.UTF_8)
        );
    }

    public CsrfTokenView toView(String token) {
        return new CsrfTokenView(CSRF_PARAM_NAME, CSRF_HEADER_NAME, token);
    }
}
