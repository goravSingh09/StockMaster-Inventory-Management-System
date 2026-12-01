package com.stockmaster.dto;

import com.stockmaster.entity.Admin;
import java.io.Serializable;

/**
 * Minimal authenticated administrator summary stored in HttpSession.
 * Intentionally excludes passwordHash and other sensitive account fields.
 */
public class AdminSessionDto implements Serializable {

    private static final long serialVersionUID = 1L;

    private final Long id;
    private final String username;
    private final String fullName;
    private final String role;

    public AdminSessionDto(Long id, String username, String fullName, String role) {
        this.id = id;
        this.username = username;
        this.fullName = fullName;
        this.role = role;
    }

    public static AdminSessionDto fromEntity(Admin admin) {
        if (admin == null) {
            return null;
        }
        return new AdminSessionDto(
                admin.getId(),
                admin.getUsername(),
                admin.getFullName(),
                admin.getRole()
        );
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getFullName() {
        return fullName;
    }

    public String getRole() {
        return role;
    }
}
