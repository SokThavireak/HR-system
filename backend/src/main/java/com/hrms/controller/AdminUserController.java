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
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;

@RestController
@RequestMapping("/api/v1/admin/users")
@PreAuthorize("hasAnyRole('HR_ADMIN', 'SUPER_ADMIN')")
@RequiredArgsConstructor
public class AdminUserController {

    private final UserRepository userRepo;
    private final com.hrms.repository.ShiftTemplateRepository templates;

    private void assignTemplate(User user, CreateUserRequest req) {
        if ((req.getLunchStart() == null) != (req.getLunchEnd() == null)) {
            throw new IllegalArgumentException("Provide both 1st check-out and 2nd check-in times");
        }
        if (req.getShiftTemplateId() == null) {
            if (user.getShiftTemplateId() != null && req.getWorkStartTime() != null)
                throw new IllegalArgumentException("Choose the employee schedule before changing times");
            user.setWorkEndTime(req.getWorkEndTime());
            user.setLunchStart(req.getLunchStart());
            user.setLunchEnd(req.getLunchEnd());
            return;
        }
        var template = templates.findByIdAndSiteId(req.getShiftTemplateId(), user.getWorksite().getId())
            .orElseThrow(() -> new AccessDeniedException("Schedule outside your site"));
        var start = req.getWorkStartTime() == null ? template.getStartTime() : req.getWorkStartTime();
        var end = req.getWorkEndTime() == null ? template.getEndTime() : req.getWorkEndTime();
        template.validate(start, end);
        user.setWorkStartTime(start);
        user.setWorkEndTime(end);
        user.setLunchStart(req.getLunchStart() != null ? req.getLunchStart() : template.getLunchStart());
        user.setLunchEnd(req.getLunchEnd() != null ? req.getLunchEnd() : template.getLunchEnd());
        user.setShiftTemplateId(template.getId());
    }
    private final RoleRepository roleRepo;
    private final PasswordEncoder encoder;
    private final ActivityLogService activityLogService;

    private final com.hrms.service.SiteAccess access;

    @HrRead
    @GetMapping
    public ResponseEntity<Page<AdminUserResponse>> getUsers(@RequestParam(defaultValue = "") String search, Pageable page) {
        String term = "%" + search.trim().toLowerCase(java.util.Locale.ROOT) + "%";
        boolean masked = access.attendanceViewer();
        if (masked && !search.isBlank()) {
            throw new org.springframework.security.access.AccessDeniedException("Employee search requires HR access");
        }
        return ResponseEntity.ok(userRepo.employees(access.attendanceSite().getId(), Role.RoleName.ROLE_EMPLOYEE,
            term, page).map(user -> masked ? maskedEmployee(user) : AdminUserResponse.from(user)));
    }

    @HrRead
    @GetMapping("/{id}")
    public ResponseEntity<AdminUserResponse> getUser(@PathVariable Long id) {
        User user = com.hrms.service.SiteAccess.requireEmployee(userRepo.findById(id).orElseThrow(),
            access.attendanceSite().getId());
        return ResponseEntity.ok(access.attendanceViewer() ? maskedEmployee(user) : AdminUserResponse.from(user));
    }

    private AdminUserResponse maskedEmployee(User user) {
        return AdminUserResponse.builder().active(user.getActive())
            .worksite(com.hrms.dto.WorksiteSummaryResponse.from(user.getWorksite())).build();
    }

    private void validateEmployeeFields(CreateUserRequest req) {
        if (req.getWorksiteId() != null || (StringUtils.hasText(req.getRole()) && !"ROLE_EMPLOYEE".equals(req.getRole()))) {
            throw new AccessDeniedException("HR cannot set a site or change roles");
        }
    }

    @PostMapping
    public ResponseEntity<AdminUserResponse> createUser(@RequestBody CreateUserRequest req) {
        Worksite actorSite = access.hrSite();
        validateEmployeeFields(req);

        if (!StringUtils.hasText(req.getEmail()) || !StringUtils.hasText(req.getPassword())
                || !StringUtils.hasText(req.getFirstName()) || !StringUtils.hasText(req.getLastName())) {
            throw new IllegalArgumentException("Name, email and password are required");
        }
        if (userRepo.existsByEmail(req.getEmail().trim().toLowerCase(java.util.Locale.ROOT)))
            throw new RuntimeException("Email already exists");
        if (req.getEmployeeId() != null && !req.getEmployeeId().isBlank()
                && userRepo.findByEmployeeId(req.getEmployeeId()).isPresent())
            throw new RuntimeException("Employee ID already exists");

        Role role = roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow();
        User user = User.builder()
            .employeeId(req.getEmployeeId())
            .email(req.getEmail().trim().toLowerCase(java.util.Locale.ROOT))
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
        assignTemplate(user, req);
        User saved = userRepo.save(user);
        activityLogService.log("New employee " + saved.getFirstName() + " " + saved.getLastName()
            + " added at " + actorSite.getName(), "USER");
        return ResponseEntity.ok(AdminUserResponse.from(saved));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deactivateUser(@PathVariable Long id) {
        User user = access.employee(id);
        user.setActive(false);
        userRepo.save(user);
        activityLogService.log("Employee " + user.getFirstName() + " " + user.getLastName() + " deactivated", "USER");
        return ResponseEntity.ok().build();
    }

    @PutMapping("/{id}")
    public ResponseEntity<AdminUserResponse> updateUser(@PathVariable Long id,
                                                        @RequestBody CreateUserRequest req) {
        User user = access.employee(id);
        validateEmployeeFields(req);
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
        if (user.getShiftTemplateId() == null) user.setWorkStartTime(req.getWorkStartTime());
        assignTemplate(user, req);
        user.setHireDate(req.getHireDate());
        if (req.getIlLeaveEntitlement() != null) user.setIlLeaveEntitlement(req.getIlLeaveEntitlement());
        if (req.getSickLeaveEntitlement() != null) user.setSickLeaveEntitlement(req.getSickLeaveEntitlement());
        if (req.getSpecialLeaveEntitlement() != null) user.setSpecialLeaveEntitlement(req.getSpecialLeaveEntitlement());
        if (req.getPassword() != null && !req.getPassword().isBlank()) {
            user.setPassword(encoder.encode(req.getPassword()));
        }
        User saved = userRepo.save(user);
        activityLogService.log("Employee " + saved.getFirstName() + " " + saved.getLastName() + " details updated", "USER");
        return ResponseEntity.ok(AdminUserResponse.from(saved));
    }

    @PutMapping("/{id}/activate")
    public ResponseEntity<AdminUserResponse> activateUser(@PathVariable Long id) {
        User user = access.employee(id);
        user.setActive(true);
        return ResponseEntity.ok(AdminUserResponse.from(userRepo.save(user)));
    }

    @PutMapping("/{id}/role")
    public void updateRole(@PathVariable Long id) {
        throw new AccessDeniedException("HR cannot change roles");
    }

    @PutMapping("/{id}/reset-password")
    public ResponseEntity<Void> resetPassword(@PathVariable Long id, @RequestBody ResetPwdRequest req) {
        User user = access.employee(id);
        user.setPassword(encoder.encode(req.getNewPassword()));
        userRepo.save(user);
        return ResponseEntity.ok().build();
    }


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
        private Long shiftTemplateId;
        private java.time.LocalTime workEndTime;
        private java.time.LocalTime lunchStart;
        private java.time.LocalTime lunchEnd;
        private java.time.LocalDate hireDate;
        private String role;
        private Long worksiteId;
        private Integer ilLeaveEntitlement;
        private Integer sickLeaveEntitlement;
        private Integer specialLeaveEntitlement;
    }
}
