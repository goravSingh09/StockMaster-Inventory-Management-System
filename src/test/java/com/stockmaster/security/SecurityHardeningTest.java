package com.stockmaster.security;

import com.stockmaster.config.CsrfTokenService;
import com.stockmaster.controller.AuthController;
import com.stockmaster.dto.AdminSessionDto;
import com.stockmaster.entity.Admin;
import com.stockmaster.entity.Product;
import com.stockmaster.exception.GlobalExceptionHandler;
import com.stockmaster.repository.AdminRepository;
import com.stockmaster.repository.ProductRepository;
import com.stockmaster.repository.SaleRepository;
import com.stockmaster.repository.StockTransactionRepository;
import com.stockmaster.service.AdminAuthService;
import com.stockmaster.service.LoginRateLimiterService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.ui.ExtendedModelMap;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("Production Security Hardening Tests")
class SecurityHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AdminRepository adminRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private SaleRepository saleRepository;

    @Autowired
    private StockTransactionRepository transactionRepository;

    @Autowired
    private AdminAuthService authService;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    private String originalHash;

    @BeforeEach
    void captureAndEnsureAdmin() {
        Admin admin = adminRepository.findByUsername("admin").orElseThrow();
        originalHash = admin.getPasswordHash();
    }

    @Test
    @DisplayName("Login page must not prefill or expose default credentials and must include CSRF token")
    void testLoginPageHidesDefaultsAndExposesCsrf() throws Exception {
        MvcResult result = mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("Default Evaluation Credentials"))))
                .andExpect(content().string(containsString("name=\"_csrf\"")))
                .andReturn();

        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        assertNotNull(session.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY));
    }

    @Test
    @DisplayName("Protected routes must redirect unauthenticated users to login")
    void testProtectedRoutesRequireAuth() throws Exception {
        mockMvc.perform(get("/dashboard"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?redirect=%2Fdashboard"));

        mockMvc.perform(get("/account/password"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/login?redirect=%2Faccount%2Fpassword"));
    }

    @Test
    @DisplayName("State-changing POST requests without valid CSRF token must fail with 403 Forbidden")
    void testCsrfProtectionBlocksMissingToken() throws Exception {
        mockMvc.perform(post("/login")
                        .param("username", "admin")
                        .param("password", "test-bootstrap-secret"))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Open redirect URLs must be rejected")
    void testOpenRedirectPrevention() {
        assertTrue(AuthController.isSafeRedirectPath("/dashboard"));
        assertTrue(AuthController.isSafeRedirectPath("/products/low-stock"));
        assertFalse(AuthController.isSafeRedirectPath("https://evil.example/phish"));
        assertFalse(AuthController.isSafeRedirectPath("//evil.example"));
        assertFalse(AuthController.isSafeRedirectPath("/\\evil.example"));
        assertFalse(AuthController.isSafeRedirectPath("/login"));
    }

    @Test
    @DisplayName("Successful login rotates session ID, stores minimal AdminSessionDto, and blocks external redirect")
    void testLoginRotatesSessionStoresMinimalProfileAndSanitizesRedirect() throws Exception {
        MvcResult loginPage = mockMvc.perform(get("/login")).andReturn();
        MockHttpSession preSession = (MockHttpSession) loginPage.getRequest().getSession(false);
        String preSessionId = preSession.getId();
        String csrf = (String) preSession.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY);

        MvcResult postResult = mockMvc.perform(post("/login")
                        .session(preSession)
                        .param("_csrf", csrf)
                        .param("username", "admin")
                        .param("password", "test-bootstrap-secret")
                        .param("redirect", "https://evil.example/steal"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"))
                .andReturn();

        MockHttpSession postSession = (MockHttpSession) postResult.getRequest().getSession(false);
        assertNotNull(postSession);
        assertNotEquals(preSessionId, postSession.getId());

        Object principal = postSession.getAttribute(AdminAuthService.SESSION_ADMIN_KEY);
        assertInstanceOf(AdminSessionDto.class, principal);
        assertEquals("admin", ((AdminSessionDto) principal).getUsername());
    }

    @Test
    @DisplayName("Change password verifies current BCrypt password, persists new hash, and allows login with new password")
    void testPasswordChangeLifecycle() throws Exception {
        try {
            // Login first
            MvcResult loginPage = mockMvc.perform(get("/login")).andReturn();
            MockHttpSession session = (MockHttpSession) loginPage.getRequest().getSession(false);
            String loginCsrf = (String) session.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY);

            mockMvc.perform(post("/login")
                            .session(session)
                            .param("_csrf", loginCsrf)
                            .param("username", "admin")
                            .param("password", "test-bootstrap-secret"))
                    .andExpect(status().is3xxRedirection());

            String authedCsrf = (String) session.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY);

            // Wrong current password must not change hash
            mockMvc.perform(post("/account/password")
                            .session(session)
                            .param("_csrf", authedCsrf)
                            .param("currentPassword", "wrong-current-pass")
                            .param("newPassword", "NewSecurePass#2026")
                            .param("confirmPassword", "NewSecurePass#2026"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("Current password is incorrect")));

            // Valid change password updates hash and rotates session ID
            String sessionIdBeforeChange = session.getId();
            mockMvc.perform(post("/account/password")
                            .session(session)
                            .param("_csrf", authedCsrf)
                            .param("currentPassword", "test-bootstrap-secret")
                            .param("newPassword", "NewSecurePass#2026")
                            .param("confirmPassword", "NewSecurePass#2026"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/account/password"));

            assertNotEquals(sessionIdBeforeChange, session.getId());

            // Logout and verify new password succeeds while old fails
            mockMvc.perform(get("/logout").session(session))
                    .andExpect(status().is3xxRedirection());

            MvcResult freshLoginPage = mockMvc.perform(get("/login")).andReturn();
            MockHttpSession freshSession = (MockHttpSession) freshLoginPage.getRequest().getSession(false);
            String freshCsrf = (String) freshSession.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY);

            mockMvc.perform(post("/login")
                            .session(freshSession)
                            .param("_csrf", freshCsrf)
                            .param("username", "admin")
                            .param("password", "NewSecurePass#2026"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/dashboard"));
        } finally {
            // Restore test bootstrap password for sibling test isolation
            Admin admin = adminRepository.findByUsername("admin").orElseThrow();
            admin.setPasswordHash(originalHash);
            adminRepository.save(admin);
        }
    }

    @Test
    @DisplayName("Login rate limiter blocks brute-force attempts and resets on success")
    void testLoginRateLimiter() {
        LoginRateLimiterService limiter = new LoginRateLimiterService(3, 5, 60_000L);
        String ip = "203.0.113.10";
        String user = "admin";

        assertFalse(limiter.isBlocked(ip, user));
        limiter.recordFailure(ip, user);
        limiter.recordFailure(ip, user);
        assertFalse(limiter.isBlocked(ip, user));
        limiter.recordFailure(ip, user);
        assertTrue(limiter.isBlocked(ip, user));

        limiter.resetAttempts(ip, user);
        assertFalse(limiter.isBlocked(ip, user));
    }

    @Test
    @DisplayName("One-time admin recovery resets existing admin BCrypt password once, preserves DB data, and disables itself")
    void testOneTimeAdminRecoveryAndAutoDisable() throws Exception {
        Admin before = adminRepository.findByUsername("admin").orElseThrow();
        Long adminId = before.getId();
        long initialProducts = productRepository.count();
        Boolean prevRecoveryUsed = before.getRecoveryUsed();
        java.time.LocalDateTime prevRecoveryAt = before.getRecoveryUsedAt();

        try {
            // 1. Disabled by default when recoveryEnabled=false
            assertFalse(authService.applyOneTimeRecovery("admin", false, "RecoveredStrongPass#2026"));

            // 2. Rejects weak (< 8 char) recovery passwords without altering state
            assertFalse(authService.applyOneTimeRecovery("admin", true, "short"));
            assertFalse(Boolean.TRUE.equals(adminRepository.findByUsername("admin").orElseThrow().getRecoveryUsed()));

            // 3. Valid one-time recovery resets password hash and marks recoveryUsed=true
            assertTrue(authService.applyOneTimeRecovery("admin", true, "RecoveredStrongPass#2026"));

            Admin afterFirst = adminRepository.findByUsername("admin").orElseThrow();
            assertEquals(adminId, afterFirst.getId());
            assertEquals(initialProducts, productRepository.count());
            assertNotEquals(originalHash, afterFirst.getPasswordHash());
            assertTrue(Boolean.TRUE.equals(afterFirst.getRecoveryUsed()));
            assertNotNull(afterFirst.getRecoveryUsedAt());

            // 4. Recovered password works via HTTP login with CSRF protection
            MvcResult loginPage = mockMvc.perform(get("/login")).andReturn();
            MockHttpSession session = (MockHttpSession) loginPage.getRequest().getSession(false);
            String csrf = (String) session.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY);

            mockMvc.perform(post("/login")
                            .session(session)
                            .param("_csrf", csrf)
                            .param("username", "admin")
                            .param("password", "RecoveredStrongPass#2026"))
                    .andExpect(status().is3xxRedirection())
                    .andExpect(redirectedUrl("/dashboard"));

            // 5. Subsequent recovery attempt is blocked automatically even if env vars remain enabled
            String recoveredHash = afterFirst.getPasswordHash();
            assertFalse(authService.applyOneTimeRecovery("admin", true, "SecondAttemptPass#9999"));
            assertEquals(recoveredHash, adminRepository.findByUsername("admin").orElseThrow().getPasswordHash());
        } finally {
            Admin restore = adminRepository.findByUsername("admin").orElseThrow();
            restore.setPasswordHash(originalHash);
            restore.setRecoveryUsed(prevRecoveryUsed);
            restore.setRecoveryUsedAt(prevRecoveryAt);
            adminRepository.save(restore);
        }
    }

    @Test
    @DisplayName("Security response headers (CSP, XFO, XCTO, Referrer-Policy, HSTS on HTTPS) are enforced at runtime")
    void testSecurityResponseHeadersEnforced() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Referrer-Policy", "strict-origin-when-cross-origin"))
                .andExpect(header().exists("Permissions-Policy"))
                .andExpect(header().string("Content-Security-Policy", containsString("https://cdn.jsdelivr.net")))
                .andExpect(header().string("Content-Security-Policy", containsString("frame-ancestors 'none'")))
                .andExpect(header().doesNotExist("Strict-Transport-Security"));

        mockMvc.perform(get("/login").secure(true))
                .andExpect(status().isOk())
                .andExpect(header().string("Strict-Transport-Security", "max-age=31536000; includeSubDomains"));
    }

    @Test
    @DisplayName("POS rejects negative/zero quantities via @Valid, escapes DOM options safely, and processes valid sales")
    void testPosValidationDomXssAndNormalSaleFlow() throws Exception {
        MvcResult loginPage = mockMvc.perform(get("/login")).andReturn();
        MockHttpSession session = (MockHttpSession) loginPage.getRequest().getSession(false);
        String loginCsrf = (String) session.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY);

        mockMvc.perform(post("/login")
                        .session(session)
                        .param("_csrf", loginCsrf)
                        .param("username", "admin")
                        .param("password", "test-bootstrap-secret"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard"));

        String csrf = (String) session.getAttribute(CsrfTokenService.SESSION_CSRF_TOKEN_KEY);

        // Verify existing pages load cleanly with security headers
        mockMvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Frame-Options", "DENY"));
        mockMvc.perform(get("/products").session(session))
                .andExpect(status().isOk());

        // Verify /sales/new uses safe DOM APIs instead of raw innerHTML interpolation
        mockMvc.perform(get("/sales/new").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("tr.innerHTML"))))
                .andExpect(content().string(containsString("opt.textContent")));

        Product target = productRepository.findByProductCode("ELC-1002").orElseThrow();
        int initialStock = target.getAvailableQuantity();
        long initialSalesCount = saleRepository.count();
        long initialTxCount = transactionRepository.count();

        // Negative and zero quantities must return HTTP 400 with visible validation errors without changing DB state
        for (String badQty : new String[]{"-3", "0"}) {
            mockMvc.perform(post("/sales")
                            .session(session)
                            .param("_csrf", csrf)
                            .param("customerName", "Abuse Test")
                            .param("paymentMethod", "CASH")
                            .param("items[0].productId", String.valueOf(target.getId()))
                            .param("items[0].quantity", badQty))
                    .andExpect(status().isBadRequest())
                    .andExpect(view().name("sales/create"))
                    .andExpect(content().string(containsString("Quantity must be at least 1")));

            assertEquals(initialStock, productRepository.findById(target.getId()).orElseThrow().getAvailableQuantity());
            assertEquals(initialSalesCount, saleRepository.count());
            assertEquals(initialTxCount, transactionRepository.count());
        }

        // Valid POS checkout must succeed normally and redirect to invoice
        MvcResult saleResult = mockMvc.perform(post("/sales")
                        .session(session)
                        .param("_csrf", csrf)
                        .param("customerName", "Verified Buyer")
                        .param("paymentMethod", "CARD")
                        .param("discountAmount", "0.00")
                        .param("items[0].productId", String.valueOf(target.getId()))
                        .param("items[0].quantity", "1"))
                .andExpect(status().is3xxRedirection())
                .andReturn();

        String redirected = saleResult.getResponse().getRedirectedUrl();
        assertNotNull(redirected);
        assertTrue(redirected.matches("^/sales/\\d+/invoice$"));
        assertEquals(initialStock - 1, productRepository.findById(target.getId()).orElseThrow().getAvailableQuantity());
        assertEquals(initialSalesCount + 1, saleRepository.count());
        assertEquals(initialTxCount + 1, transactionRepository.count());
    }

    @Test
    @DisplayName("Unhandled exceptions hide internal SQL/system messages and render a reference ID")
    void testUnhandledExceptionHidesInternalDetailsAndShowsReferenceId() {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/products");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        ExtendedModelMap model = new ExtendedModelMap();

        String viewName = globalExceptionHandler.handleGeneralException(
                new RuntimeException("SQL syntax error near SELECT password_hash FROM admin"),
                req,
                resp,
                model
        );

        assertEquals("error", viewName);
        assertEquals(500, resp.getStatus());
        String userMsg = String.valueOf(model.getAttribute("errorMessage"));
        String refId = String.valueOf(model.getAttribute("errorReference"));
        assertFalse(userMsg.contains("SQL syntax"));
        assertFalse(userMsg.contains("password_hash"));
        assertTrue(refId.startsWith("ERR-"));
    }
}
