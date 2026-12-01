package com.stockmaster.config;

import com.stockmaster.controller.AuthController;
import com.stockmaster.service.AdminAuthService;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (DispatcherType.ERROR.equals(request.getDispatcherType())) {
            return true;
        }

        String uri = request.getRequestURI();

        // Allow static resources, login, and error pages without authentication
        if (uri.startsWith("/login") ||
            uri.startsWith("/logout") ||
            uri.startsWith("/css/") ||
            uri.startsWith("/js/") ||
            uri.startsWith("/images/") ||
            uri.startsWith("/error") ||
            uri.startsWith("/api/public/")) {
            return true;
        }

        HttpSession session = request.getSession(false);
        if (session != null && session.getAttribute(AdminAuthService.SESSION_ADMIN_KEY) != null) {
            return true; // Authenticated
        }

        String target = AuthController.isSafeRedirectPath(uri) ? uri : "/dashboard";
        String encodedTarget = URLEncoder.encode(target, StandardCharsets.UTF_8);
        response.sendRedirect(request.getContextPath() + "/login?redirect=" + encodedTarget);
        return false;
    }
}
