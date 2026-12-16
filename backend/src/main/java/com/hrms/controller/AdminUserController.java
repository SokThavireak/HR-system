package com.hrms.controller;

import com.hrms.dto.AdminUserResponse;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.RoleRepository;
import com.hrms.repository.UserRepository;
import com.hrms.service.ActivityLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasRole('HR_ADMIN')")
@RequiredArgsConstructor
public class AdminUserController {

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder encoder;
    private final ActivityLogService activityLogService;

    private User actingUser(UserDetails ud) {
        return userRepo.findByEmail(ud.getUsername())
            .orElseThrow(() -> new RuntimeException("User not found"));
    }

    @GetMapping
    public ResponseEntity<Page<AdminUserResponse>> getUsers(@RequestParam(required = false) String search, Pageable page) {
        Page<User> users;
        if (search == null || search.isBlank()) {
            users = userRepo.findAll(page);
        } else {
            users = userRepo
                .findByFirstNameContainingIgnoreCaseOrLastNameContainingIgnoreCaseOrEmailContainingIgnoreCase(
                    search, search, search, page);
        }
        return ResponseEntity.ok(users.map(AdminUserResponse::from));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AdminUserResponse> getUser(@PathVariable Long id) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("User not found"));
        return ResponseEntity.ok(AdminUserResponse.from(user));
    }

    @PostMapping
    public ResponseEntity<AdminUserResponse> createUser(@AuthenticationPrincipal UserDetails ud,
                                                        @RequestBody CreateUserRequest req) {
        User actor = actingUser(ud);
        Worksite actorSite = actor.getWorksite();
        if (actorSite == null || !Boolean.TRUE.equals(actorSite.getActive())) {
            throw new AccessDeniedException(
                "HR administrator must be assigned to an active worksite before creating employees");
        }

        // HR may only create normal employees (ROLE_EMPLOYEE)
        Role.RoleName requestedRole = StringUtils.hasText(req.getRole())
            ? Role.RoleName.valueOf(req.getRole().trim())
            : Role.RoleName.ROLE_EMPLOYEE;
        if (requestedRole != Role.RoleName.ROLE_EMPLOYEE) {
            throw new AccessDeniedException("HR administrators can only create standard employee accounts");
        }

        // HR may only create employees at their own assigned worksite
        if (req.getWorksiteId() != null && !req.getWorksiteId().equals(actorSite.getId())) {
            throw new AccessDeniedException("HR administrators can only create employees at their own assigned worksite");
        }

        if (userRepo.existsByEmail(req.getEmail()))
            throw new RuntimeException("Email already exists");
        if (req.getEmployeeId() != null && !req.getEmployeeId().isBlank()
                && userRepo.findByEmployeeId(req.getEmployeeId()).isPresent())
            throw new RuntimeException("Employee ID already exists");

        Role role = roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow();
        User user = User.builder()
            .employeeId(req.getEmployeeId())
            .email(req.getEmail())
            .password(encoder.encode(req.getPassword()))
            .firstName(req.getFirstName())
            .lastName(req.getLastName())
            .phone(req.getPhone())
            .department(req.getDepartment())
            .position(req.getPosition())
            .baseSalary(req.getBaseSalary() != null ? new BigDecimal(req.getBaseSalary()) : null)
            .workHoursPerDay(req.getWorkHoursPerDay())
            .workingDaysPerMonth(req.getWorkingDaysPerMonth())
            .workStartTime(req.getWorkStartTime())
            .hireDate(req.getHireDate())
            .worksite(actorSite)
            .active(true)
            .build();
        user.getRoles().add(role);
        User saved = userRepo.save(user);
        activityLogService.log("New employee " + saved.getFirstName() + " " + saved.getLastName()
            + " added at " + actorSite.getName(), "USER");
        return ResponseEntity.ok(AdminUserResponse.from(saved));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivateUser(@PathVariable Long id) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("User not found"));
        user.setActive(false);
        userRepo.save(user);
        activityLogService.log("Employee " + user.getFirstName() + " " + user.getLastName() + " deactivated", "USER");
        return ResponseEntity.ok().build();
    }

    @PutMapping("/{id}")
    public ResponseEntity<AdminUserResponse> updateUser(@PathVariable Long id,
                                                        @AuthenticationPrincipal UserDetails ud,
                                                        @RequestBody CreateUserRequest req) {
        User actor = actingUser(ud);
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("User not found"));

        if (req.getWorksiteId() != null) {
            if (actor.getWorksite() == null || !req.getWorksiteId().equals(actor.getWorksite().getId())) {
                throw new AccessDeniedException("Only Super Admin can reassign users across worksites");
            }
        }
        if (req.getRole() != null && !req.getRole().isBlank()) {
            Role.RoleName requestedRole = Role.RoleName.valueOf(req.getRole().trim());
            if (requestedRole == Role.RoleName.ROLE_SUPER_ADMIN || requestedRole == Role.RoleName.ROLE_HR_ADMIN) {
                throw new AccessDeniedException("HR administrators cannot grant administrative roles");
            }
        }

        user.setFirstName(req.getFirstName());
        user.setLastName(req.getLastName());
        user.setPhone(req.getPhone());
        user.setDepartment(req.getDepartment());
        user.setPosition(req.getPosition());
        user.setEmail(req.getEmail());
        user.setEmployeeId(req.getEmployeeId());
        user.setBaseSalary(req.getBaseSalary() != null ? new BigDecimal(req.getBaseSalary()) : null);
        user.setWorkHoursPerDay(req.getWorkHoursPerDay());
        user.setWorkingDaysPerMonth(req.getWorkingDaysPerMonth());
        user.setWorkStartTime(req.getWorkStartTime());
        user.setHireDate(req.getHireDate());
        if (req.getIlLeaveEntitlement() != null) user.setIlLeaveEntitlement(req.getIlLeaveEntitlement());
        if (req.getSickLeaveEntitlement() != null) user.setSickLeaveEntitlement(req.getSickLeaveEntitlement());
        if (req.getSpecialLeaveEntitlement() != null) user.setSpecialLeaveEntitlement(req.getSpecialLeaveEntitlement());
        if (req.getPassword() != null && !req.getPassword().isBlank()) {
            user.setPassword(encoder.encode(req.getPassword()));
        }
        if (req.getRole() != null && !req.getRole().isBlank()) {
            Role role = roleRepo.findByName(Role.RoleName.valueOf(req.getRole())).orElseThrow();
            user.getRoles().clear();
            user.getRoles().add(role);
        }
        User saved = userRepo.save(user);
        activityLogService.log("Employee " + saved.getFirstName() + " " + saved.getLastName() + " details updated", "USER");
        return ResponseEntity.ok(AdminUserResponse.from(saved));
    }

    @PutMapping("/{id}/activate")
    public ResponseEntity<AdminUserResponse> activateUser(@PathVariable Long id) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("User not found"));
        user.setActive(true);
        return ResponseEntity.ok(AdminUserResponse.from(userRepo.save(user)));
    }

    @PutMapping("/{id}/role")
    public ResponseEntity<AdminUserResponse> updateRole(@PathVariable Long id, @RequestBody RoleRequest req) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("User not found"));
        Role.RoleName requestedRole = Role.RoleName.valueOf(req.getRole().trim());
        if (requestedRole == Role.RoleName.ROLE_SUPER_ADMIN || requestedRole == Role.RoleName.ROLE_HR_ADMIN) {
            throw new AccessDeniedException("HR administrators cannot grant administrative roles");
        }
        Role role = roleRepo.findByName(requestedRole).orElseThrow();
        user.getRoles().clear();
        user.getRoles().add(role);
        return ResponseEntity.ok(AdminUserResponse.from(userRepo.save(user)));
    }

    @PutMapping("/{id}/reset-password")
    public ResponseEntity<Void> resetPassword(@PathVariable Long id, @RequestBody ResetPwdRequest req) {
        User user = userRepo.findById(id).orElseThrow(() -> new RuntimeException("User not found"));
        user.setPassword(encoder.encode(req.getNewPassword()));
        userRepo.save(user);
        return ResponseEntity.ok().build();
    }

    @lombok.Data
    public static class RoleRequest { private String role; }

    @lombok.Data
    public static class ResetPwdRequest { private String newPassword; }

    @lombok.Data
    public static class CreateUserRequest {
        private String employeeId;
        private String email;
        private String password;
        private String firstName;
        private String lastName;
        private String phone;
        private String department;
        private String position;
        private String baseSalary;
        private Double workHoursPerDay;
        private Integer workingDaysPerMonth;
        private java.time.LocalTime workStartTime;
        private java.time.LocalDate hireDate;
        private String role;
        private Long worksiteId;
        private Integer ilLeaveEntitlement;
        private Integer sickLeaveEntitlement;
        private Integer specialLeaveEntitlement;
    }
}
