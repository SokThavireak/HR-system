package com.hrms.config;

import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.repository.RoleRepository;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.Set;

/**
 * Securely provisions the initial Super Admin account strictly from external
 * environment variables (APP_SUPER_ADMIN_EMAIL and APP_SUPER_ADMIN_PASSWORD).
 * Never embeds default passwords, never overwrites an existing account, and never logs secrets.
 */
@Component
@Order(2)
@RequiredArgsConstructor
public class SuperAdminBootstrapper implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(SuperAdminBootstrapper.class);

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.super-admin.email:}")
    private String superAdminEmail;

    @Value("${app.super-admin.password:}")
    private String superAdminPassword;

    @Value("${app.super-admin.first-name:Super}")
    private String superAdminFirstName;

    @Value("${app.super-admin.last-name:Admin}")
    private String superAdminLastName;

    @Override
    @org.springframework.transaction.annotation.Transactional
    public void run(String... args) {
        boolean hasEmail = StringUtils.hasText(superAdminEmail);
        boolean hasPassword = StringUtils.hasText(superAdminPassword);

        if (!hasEmail && !hasPassword) {
            return;
        }
        if (!hasEmail || !hasPassword) {
            throw new IllegalStateException(
                "Both app.super-admin.email (APP_SUPER_ADMIN_EMAIL) and app.super-admin.password (APP_SUPER_ADMIN_PASSWORD) must be provided together.");
        }
        if (superAdminPassword.length() < 12) {
            throw new IllegalStateException(
                "app.super-admin.password (APP_SUPER_ADMIN_PASSWORD) must be at least 12 characters long.");
        }

        String normalizedEmail = superAdminEmail.trim().toLowerCase();
        Role superAdminRole = roleRepo.lockByName(Role.RoleName.ROLE_SUPER_ADMIN).orElseThrow();
        if (userRepo.existsByRoles_Name(Role.RoleName.ROLE_SUPER_ADMIN)) {
            return;
        }
        if (userRepo.existsByEmail(normalizedEmail)) {
            throw new IllegalStateException("Bootstrap requires an unused account email");
        }
        User superAdmin = User.builder()
            .email(normalizedEmail)
            .password(passwordEncoder.encode(superAdminPassword))
            .firstName(superAdminFirstName)
            .lastName(superAdminLastName)
            .department("Administration")
            .position("Super Administrator")
            .active(true)
            .roles(new HashSet<>(Set.of(superAdminRole)))
            .build();
        userRepo.save(superAdmin);
        log.info("[SuperAdminBootstrapper] Provisioned initial Super Admin account.");
    }
}
