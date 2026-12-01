package com.stockmaster.controller;

import com.stockmaster.config.CsrfTokenService;
import com.stockmaster.service.AdminAuthService;
import com.stockmaster.service.LoginRateLimiterService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class AuthController {

    private final AdminAuthService authService;
    private final LoginRateLimiterService rateLimiterService;
    private final CsrfTokenService csrfTokenService;

    public AuthController(AdminAuthService authService,
                          LoginRateLimiterService rateLimiterService,
                          CsrfTokenService csrfTokenService) {
        this.authService = authService;
        this.rateLimiterService = rateLimiterService;
        this.csrfTokenService = csrfTokenService;
    }

    @GetMapping("/login")
    public String loginPage(@RequestParam(value = "error", required = false) String error,
                            @RequestParam(value = "logout", required = false) String logout,
                            @RequestParam(value = "redirect", required = false) String redirect,
                            HttpSession session,
                            Model model) {
        if (authService.isLoggedIn(session)) {
            return "redirect:/dashboard";
        }

        if (error != null) {
            model.addAttribute("errorMessage", "Invalid username or password. Please try again.");
        }
        if (logout != null) {
            model.addAttribute("successMessage", "You have been logged out successfully.");
        }
        model.addAttribute("redirect", isSafeRedirectPath(redirect) ? redirect : "");
        return "login";
    }

    @PostMapping("/login")
    public String processLogin(@RequestParam("username") String username,
                               @RequestParam("password") String password,
                               @RequestParam(value = "redirect", required = false) String redirect,
                               HttpServletRequest request,
                               HttpServletResponse response,
                               Model model,
                               RedirectAttributes redirectAttributes) {
        String clientIp = extractClientIp(request);

        if (rateLimiterService.isBlocked(clientIp, username)) {
            response.setStatus(429);
            HttpSession session = request.getSession(true);
            String token = csrfTokenService.getOrCreateToken(session);
            request.setAttribute(CsrfTokenService.REQUEST_ATTR_CSRF, csrfTokenService.toView(token));
            model.addAttribute("errorMessage", "Too many failed login attempts. Please wait 15 minutes before trying again.");
            model.addAttribute("redirect", isSafeRedirectPath(redirect) ? redirect : "");
            return "login";
        }

        boolean authenticated = authService.authenticate(username, password, request);
        if (authenticated) {
            rateLimiterService.resetAttempts(clientIp, username);
            redirectAttributes.addFlashAttribute("successMessage", "Welcome back, " + username.trim() + "!");
            if (isSafeRedirectPath(redirect)) {
                return "redirect:" + redirect;
            }
            return "redirect:/dashboard";
        }

        rateLimiterService.recordFailure(clientIp, username);
        redirectAttributes.addFlashAttribute("errorMessage", "Invalid username or password. Please try again.");
        if (isSafeRedirectPath(redirect)) {
            redirectAttributes.addAttribute("redirect", redirect);
        }
        return "redirect:/login";
    }

    @GetMapping("/logout")
    public String logout(HttpSession session, RedirectAttributes redirectAttributes) {
        authService.logout(session);
        redirectAttributes.addFlashAttribute("successMessage", "You have safely logged out.");
        return "redirect:/login?logout";
    }

    /**
     * Restricts post-login redirects strictly to local relative application paths.
     */
    public static boolean isSafeRedirectPath(String redirect) {
        if (redirect == null || redirect.isBlank()) {
            return false;
        }
        String trimmed = redirect.trim();
        if (!trimmed.startsWith("/") || trimmed.startsWith("//") || trimmed.startsWith("/\\")) {
            return false;
        }
        if (trimmed.contains("://") || trimmed.contains("\r") || trimmed.contains("\n") || trimmed.contains("\\")) {
            return false;
        }
        return !trimmed.startsWith("/login") && !trimmed.startsWith("/logout");
    }

    private String extractClientIp(HttpServletRequest request) {
        String forwardedFor = request.getHeader("X-Forwarded-For");
        if (forwardedFor != null && !forwardedFor.isBlank()) {
            return forwardedFor.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
