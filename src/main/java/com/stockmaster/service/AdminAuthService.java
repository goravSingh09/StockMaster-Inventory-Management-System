package com.stockmaster.service;

import com.stockmaster.config.CsrfTokenService;
import com.stockmaster.dto.AdminSessionDto;
import com.stockmaster.entity.Admin;
import com.stockmaster.repository.AdminRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class AdminAuthService {

    private static final Logger log = LoggerFactory.getLogger(AdminAuthService.class);
    public static final String SESSION_ADMIN_KEY = "LOGGED_IN_ADMIN";

    private final AdminRepository adminRepository;
    private final CsrfTokenService csrfTokenService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Autowired
    public AdminAuthService(AdminRepository adminRepository, CsrfTokenService csrfTokenService) {
        this.adminRepository = adminRepository;
        this.csrfTokenService = csrfTokenService;
    }

    public AdminAuthService(AdminRepository adminRepository) {
        this(adminRepository, new CsrfTokenService());
    }

    public boolean authenticate(String username, String rawPassword, HttpServletRequest request) {
        if (username == null || rawPassword == null || request == null) {
            return false;
        }

        Optional<Admin> adminOpt = adminRepository.findByUsername(username.trim());
        if (adminOpt.isPresent()) {
            Admin admin = adminOpt.get();
            if (passwordEncoder.matches(rawPassword, admin.getPasswordHash())) {
                HttpSession session = request.getSession(true);
                // Rotate session ID to defeat session fixation attacks
                if (!session.isNew()) {
                    request.changeSessionId();
                }
                session.setAttribute(SESSION_ADMIN_KEY, AdminSessionDto.fromEntity(admin));
                csrfTokenService.rotateToken(session);
                return true;
            }
        }
        return false;
    }

    public boolean authenticate(String username, String rawPassword, HttpSession session) {
        if (username == null || rawPassword == null || session == null) {
            return false;
        }

        Optional<Admin> adminOpt = adminRepository.findByUsername(username.trim());
        if (adminOpt.isPresent()) {
            Admin admin = adminOpt.get();
            if (passwordEncoder.matches(rawPassword, admin.getPasswordHash())) {
                session.setAttribute(SESSION_ADMIN_KEY, AdminSessionDto.fromEntity(admin));
                csrfTokenService.rotateToken(session);
                return true;
            }
        }
        return false;
    }

    @Transactional
    public void changePassword(String username, String currentPassword, String newPassword) {
        if (username == null || username.isBlank()) {
            throw new IllegalStateException("Authenticated administrator context is missing.");
        }
        if (currentPassword == null || currentPassword.isBlank()) {
            throw new IllegalArgumentException("Current password is required.");
        }
        if (newPassword == null || newPassword.length() < 8) {
            throw new IllegalArgumentException("New password must be at least 8 characters long.");
        }

        Admin admin = adminRepository.findByUsername(username.trim())
                .orElseThrow(() -> new IllegalStateException("Administrator account could not be found."));

        if (!passwordEncoder.matches(currentPassword, admin.getPasswordHash())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }
        if (passwordEncoder.matches(newPassword, admin.getPasswordHash())) {
            throw new IllegalArgumentException("New password must be different from your current password.");
        }

        admin.setPasswordHash(passwordEncoder.encode(newPassword));
        adminRepository.save(admin);
    }

    /**
     * Performs a strict one-time administrator password reset from server environment configuration.
     * Persists a one-time lock on the admin record so subsequent restarts will not re-apply recovery.
     *
     * @return true if the password was reset on this invocation; false otherwise.
     */
    @Transactional
    public boolean applyOneTimeRecovery(String username, boolean recoveryEnabled, String recoveryPassword) {
        if (!recoveryEnabled) {
            return false;
        }

        String targetUsername = (username == null || username.isBlank()) ? "admin" : username.trim();

        if (recoveryPassword == null || recoveryPassword.isBlank()) {
            log.warn("ADMIN_RECOVERY_ENABLED is true, but ADMIN_RECOVERY_PASSWORD is empty. Skipping recovery.");
            return false;
        }

        if (recoveryPassword.length() < 8) {
            log.error("ADMIN_RECOVERY_PASSWORD must be at least 8 characters. Skipping one-time recovery.");
            return false;
        }

        Optional<Admin> adminOpt = adminRepository.findByUsername(targetUsername);
        if (adminOpt.isEmpty()) {
            log.warn("Administrator '{}' was not found in the database. Skipping one-time recovery.", targetUsername);
            return false;
        }

        Admin admin = adminOpt.get();
        if (Boolean.TRUE.equals(admin.getRecoveryUsed())) {
            log.warn("One-time administrator recovery for '{}' was already used and is disabled. Remove ADMIN_RECOVERY_ENABLED and ADMIN_RECOVERY_PASSWORD.", targetUsername);
            return false;
        }

        admin.setPasswordHash(passwordEncoder.encode(recoveryPassword));
        admin.setRecoveryUsed(true);
        admin.setRecoveryUsedAt(LocalDateTime.now());
        adminRepository.save(admin);

        log.info("One-time administrator password recovery succeeded for '{}' and is now permanently disabled. Remove ADMIN_RECOVERY_ENABLED and ADMIN_RECOVERY_PASSWORD.", targetUsername);
        return true;
    }

    public void logout(HttpSession session) {
        if (session != null) {
            session.removeAttribute(SESSION_ADMIN_KEY);
            session.invalidate();
        }
    }

    public boolean isLoggedIn(HttpSession session) {
        return session != null && session.getAttribute(SESSION_ADMIN_KEY) != null;
    }

    public AdminSessionDto getLoggedInAdmin(HttpSession session) {
        if (session == null) {
            return null;
        }
        Object attr = session.getAttribute(SESSION_ADMIN_KEY);
        if (attr instanceof AdminSessionDto dto) {
            return dto;
        }
        if (attr instanceof Admin legacyAdmin) {
            return AdminSessionDto.fromEntity(legacyAdmin);
        }
        return null;
    }

    public String hashPassword(String rawPassword) {
        return passwordEncoder.encode(rawPassword);
    }
}
