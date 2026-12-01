package com.stockmaster.controller;

import com.stockmaster.config.CsrfTokenService;
import com.stockmaster.dto.AdminSessionDto;
import com.stockmaster.dto.ChangePasswordDto;
import com.stockmaster.service.AdminAuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/account")
public class AccountController {

    private final AdminAuthService authService;
    private final CsrfTokenService csrfTokenService;

    public AccountController(AdminAuthService authService, CsrfTokenService csrfTokenService) {
        this.authService = authService;
        this.csrfTokenService = csrfTokenService;
    }

    @GetMapping("/password")
    public String changePasswordPage(Model model) {
        if (!model.containsAttribute("changePasswordDto")) {
            model.addAttribute("changePasswordDto", new ChangePasswordDto());
        }
        model.addAttribute("activePage", "account");
        return "account/change_password";
    }

    @PostMapping("/password")
    public String processPasswordChange(@Valid @ModelAttribute("changePasswordDto") ChangePasswordDto dto,
                                        BindingResult bindingResult,
                                        HttpServletRequest request,
                                        Model model,
                                        RedirectAttributes redirectAttributes) {
        if (!bindingResult.hasErrors() && dto.getNewPassword() != null
                && !dto.getNewPassword().equals(dto.getConfirmPassword())) {
            bindingResult.rejectValue("confirmPassword", "password.mismatch", "New passwords do not match.");
        }

        if (bindingResult.hasErrors()) {
            model.addAttribute("activePage", "account");
            return "account/change_password";
        }

        HttpSession session = request.getSession(false);
        AdminSessionDto admin = authService.getLoggedInAdmin(session);
        if (admin == null) {
            return "redirect:/login";
        }

        try {
            authService.changePassword(admin.getUsername(), dto.getCurrentPassword(), dto.getNewPassword());
            request.changeSessionId();
            csrfTokenService.rotateToken(request.getSession(false));
            redirectAttributes.addFlashAttribute("successMessage", "Administrator password updated successfully.");
            return "redirect:/account/password";
        } catch (IllegalArgumentException ex) {
            model.addAttribute("errorMessage", ex.getMessage());
            model.addAttribute("activePage", "account");
            return "account/change_password";
        }
    }
}
