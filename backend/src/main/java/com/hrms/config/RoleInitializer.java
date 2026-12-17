package com.hrms.config;

import com.hrms.entity.Role;
import com.hrms.entity.Role.RoleName;
import com.hrms.repository.RoleRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Always-on initializer that ensures required application roles exist.
 * Does not create any user accounts or demo records.
 */
@Component
@Order(1)
@RequiredArgsConstructor
public class RoleInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(RoleInitializer.class);

    private final RoleRepository roleRepo;
    private final com.hrms.repository.UserRepository users;

    @Override
    public void run(String... args) {
        long lastId = users.findAll().stream().map(com.hrms.entity.User::getEmployeeId)
            .filter(id -> id != null && id.matches("[0-9]{1,6}") && Integer.parseInt(id) < 800000)
            .mapToLong(Long::parseLong).max().orElse(0);
        com.hrms.entity.User.initCounter(lastId);
        ensureRole(RoleName.ROLE_SUPER_ADMIN, "Super Administrator with worksite and HR provisioning access");
        ensureRole(RoleName.ROLE_EMPLOYEE, "Standard employee role");
        ensureRole(RoleName.ROLE_SUPER_ADMIN_VIEWER, "Super Admin Viewer with sample data only");
        ensureRole(RoleName.ROLE_HR_ADMIN, "HR Administrator for an assigned worksite");
        ensureRole(RoleName.ROLE_HR_VIEWER, "HR Viewer with read-only access");
        log.info("[RoleInitializer] Required roles verified (count={})", roleRepo.count());
    }

    private void ensureRole(RoleName name, String description) {
        roleRepo.findByName(name).orElseGet(() -> roleRepo.save(new Role(name, description)));
    }
}
