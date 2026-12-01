package com.stockmaster.config;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.util.Set;

/**
 * Synchronizer-token CSRF protection across all state-changing HTTP methods.
 */
@Component
public class CsrfInterceptor implements HandlerInterceptor {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final CsrfTokenService csrfTokenService;

    public CsrfInterceptor(CsrfTokenService csrfTokenService) {
        this.csrfTokenService = csrfTokenService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (DispatcherType.ERROR.equals(request.getDispatcherType()) || "/error".equals(request.getRequestURI())) {
            return true;
        }

        String method = request.getMethod() != null ? request.getMethod().toUpperCase() : "GET";

        if (SAFE_METHODS.contains(method)) {
            HttpSession session = request.getSession(true);
            String token = csrfTokenService.getOrCreateToken(session);
            request.setAttribute(CsrfTokenService.REQUEST_ATTR_CSRF, csrfTokenService.toView(token));
            return true;
        }

        HttpSession session = request.getSession(false);
        String submittedToken = request.getParameter(CsrfTokenService.CSRF_PARAM_NAME);
        if (submittedToken == null || submittedToken.isBlank()) {
            submittedToken = request.getHeader(CsrfTokenService.CSRF_HEADER_NAME);
        }

        if (!csrfTokenService.isValid(session, submittedToken)) {
            response.sendError(HttpServletResponse.SC_FORBIDDEN, "Invalid or missing CSRF token.");
            return false;
        }

        String currentToken = csrfTokenService.getOrCreateToken(session);
        request.setAttribute(CsrfTokenService.REQUEST_ATTR_CSRF, csrfTokenService.toView(currentToken));
        return true;
    }
}
