package com.hrms.controller;

import com.hrms.dto.AdminUserResponse;
import com.hrms.dto.WorksiteResponse;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.RoleRepository;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorksiteRepository;
import com.hrms.service.ActivityLogService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/super-admin")
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequiredArgsConstructor
public class SuperAdminController {

    private final WorksiteRepository worksiteRepo;
    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder passwordEncoder;
    private final ActivityLogService activityLogService;

    private final com.hrms.service.TelegramService telegram;
    private final com.hrms.service.SiteAccess access;

    public record Recovery(String reason) {}

    @PostMapping("/users/{id}/revoke-telegram")
    @org.springframework.transaction.annotation.Transactional
    public void revoke(@PathVariable Long id, @RequestBody Recovery input) {
        if (input.reason() == null || input.reason().isBlank() || input.reason().length() > 120)
            throw new IllegalArgumentException("Provide a verified recovery reference (up to 120 characters)");
        User employee = userRepo.findByIdForUpdate(id).orElseThrow();
        if (!com.hrms.service.SiteAccess.onlyRole(employee, Role.RoleName.ROLE_EMPLOYEE))
            throw new IllegalArgumentException("Employee account required");
        telegram.unlinkTelegram(id);
        activityLogService.log("Telegram revoked by " + access.actor().getId() + " for " + id
            + " reason " + input.reason().trim(), "SECURITY");
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','SUPER_ADMIN_VIEWER')")
    @GetMapping("/worksites")
    public ResponseEntity<List<WorksiteResponse>> listWorksites() {
        return ResponseEntity.ok(
            access.superViewerSite().map(List::of).orElseGet(worksiteRepo::findAllByOrderByNameAsc).stream()
                .map(WorksiteResponse::from)
                .collect(Collectors.toList()));
    }

    @PostMapping("/worksites")
    public ResponseEntity<WorksiteResponse> createWorksite(@RequestBody WorksiteRequest req) {
        validateWorksiteRequest(req);
        String cleanName = req.getName().trim();
        if (worksiteRepo.existsByNameIgnoreCase(cleanName)) {
            throw new RuntimeException("Worksite already exists: " + cleanName);
        }
        double radius = req.getGeofenceRadiusMeters() != null ? req.getGeofenceRadiusMeters() : 100.0;
        if (radius != 100.0) {
            throw new IllegalArgumentException("geofenceRadiusMeters must be 100 metres");
        }

        String tz = resolveAndValidateTimezone(req.getTimezone());
        Worksite site = Worksite.builder()
            .name(cleanName)
            .latitude(req.getLatitude())
            .longitude(req.getLongitude())
            .geofenceRadiusMeters(radius)
            .timezone(tz)
            .active(true)
            .build();
        Worksite saved = worksiteRepo.save(site);
        activityLogService.log("Worksite " + saved.getName() + " created", "WORKSITE");
        return ResponseEntity.ok(WorksiteResponse.from(saved));
    }

    @PutMapping("/worksites/{id}")
    public ResponseEntity<WorksiteResponse> updateWorksite(@PathVariable Long id, @RequestBody WorksiteRequest req) {
        Worksite site = worksiteRepo.findById(id)
            .orElseThrow(() -> new RuntimeException("Worksite not found"));
        if (StringUtils.hasText(req.getName())) {
            String cleanName = req.getName().trim();
            worksiteRepo.findByNameIgnoreCase(cleanName)
                .filter(existing -> !existing.getId().equals(id))
                .ifPresent(existing -> { throw new RuntimeException("Worksite already exists: " + cleanName); });
            site.setName(cleanName);
        }
        if (req.getLatitude() != null || req.getLongitude() != null) {
            Double lat = req.getLatitude() != null ? req.getLatitude() : site.getLatitude();
            Double lng = req.getLongitude() != null ? req.getLongitude() : site.getLongitude();
            validateCoordinates(lat, lng);
            site.setLatitude(lat);
            site.setLongitude(lng);
        }
        if (req.getGeofenceRadiusMeters() != null) {
            double radius = req.getGeofenceRadiusMeters();
            if (radius != 100.0) {
                throw new IllegalArgumentException("geofenceRadiusMeters must be 100 metres");
            }
            site.setGeofenceRadiusMeters(radius);
        }
        if (StringUtils.hasText(req.getTimezone())) {
            site.setTimezone(resolveAndValidateTimezone(req.getTimezone()));
        }
        if (req.getActive() != null) {
            site.setActive(req.getActive());
        }
        Worksite saved = worksiteRepo.save(site);
        activityLogService.log("Worksite " + saved.getName() + " updated", "WORKSITE");
        return ResponseEntity.ok(WorksiteResponse.from(saved));
    }

    @PostMapping("/hr-admins")
    public ResponseEntity<AdminUserResponse> createHrAdmin(@RequestBody CreateHrAdminRequest req) {
        if (!StringUtils.hasText(req.getEmail()) || !StringUtils.hasText(req.getPassword())
                || !StringUtils.hasText(req.getFirstName()) || !StringUtils.hasText(req.getLastName())) {
            throw new IllegalArgumentException("email, password, firstName, and lastName are required");
        }
        if (req.getWorksiteId() == null) {
            throw new IllegalArgumentException("worksiteId is required when creating an HR account");
        }
        String normalizedEmail = req.getEmail().trim().toLowerCase();
        if (userRepo.existsByEmail(normalizedEmail)) {
            throw new RuntimeException("Email already exists");
        }
        Worksite site = worksiteRepo.findById(req.getWorksiteId())
            .orElseThrow(() -> new RuntimeException("Worksite not found"));
        if (!Boolean.TRUE.equals(site.getActive())) {
            throw new IllegalArgumentException("Cannot assign HR account to an inactive worksite");
        }
        Role hrRole = roleRepo.findByName(Role.RoleName.ROLE_HR_ADMIN)
            .orElseThrow(() -> new IllegalStateException("ROLE_HR_ADMIN not initialized"));

        java.time.Instant expiresAt = null;
        if (req.getExpiresOn() != null) {
            if (req.getExpiresOn().isBefore(LocalDate.now(site.resolvedZoneId()))) {
                throw new IllegalArgumentException("Expiry date cannot be in the past");
            }
            expiresAt = req.getExpiresOn().atTime(23, 59, 59).atZone(site.resolvedZoneId()).toInstant();
        } else if (req.getValidDays() != null) {
            if (req.getValidDays() < 1 || req.getValidDays() > 3650) {
                throw new IllegalArgumentException("validDays must be between 1 and 3650");
            }
            expiresAt = java.time.Instant.now().plus(req.getValidDays(), java.time.temporal.ChronoUnit.DAYS);
        }

        User hr = User.builder()
            .employeeId(req.getEmployeeId())
            .email(normalizedEmail)
            .password(passwordEncoder.encode(req.getPassword()))
            .firstName(req.getFirstName().trim())
            .lastName(req.getLastName().trim())
            .phone(req.getPhone())
            .department(StringUtils.hasText(req.getDepartment()) ? req.getDepartment().trim() : "Human Resources")
            .position(StringUtils.hasText(req.getPosition()) ? req.getPosition().trim() : "HR Administrator")
            .baseSalary(req.getBaseSalary() != null ? new BigDecimal(req.getBaseSalary()) : null)
            .hireDate(req.getHireDate())
            .active(true)
            .accessExpiresAt(expiresAt)
            .worksite(site)
            .roles(new HashSet<>(Set.of(hrRole)))
            .build();
        User saved = userRepo.save(hr);
        activityLogService.log("HR account created for " + saved.getFirstName() + " " + saved.getLastName()
            + " at worksite " + site.getName()
            + (expiresAt != null ? " (expires " + expiresAt + ")" : ""), "USER");
        return ResponseEntity.ok(AdminUserResponse.from(saved));
    }

    public record HrAdminEntry(
        Long id, String firstName, String lastName, String email,
        Long worksiteId, String worksiteName, Boolean active,
        java.time.Instant accessExpiresAt, boolean expired
    ) {
        static HrAdminEntry from(User u) {
            java.time.Instant exp = u.getAccessExpiresAt();
            boolean isExpired = exp != null && !exp.isAfter(java.time.Instant.now());
            return new HrAdminEntry(
                u.getId(), u.getFirstName(), u.getLastName(), u.getEmail(),
                u.getWorksite() != null ? u.getWorksite().getId() : null,
                u.getWorksite() != null ? u.getWorksite().getName() : null,
                u.getActive(), exp, isExpired
            );
        }
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','SUPER_ADMIN_VIEWER')")
    @GetMapping("/hr-admins")
    public List<HrAdminEntry> listHrAdmins() {
        if (access.attendanceViewer()) return List.of();
        return userRepo.findAll().stream()
            .filter(u -> com.hrms.service.SiteAccess.onlyRole(u, Role.RoleName.ROLE_HR_ADMIN))
            .map(HrAdminEntry::from)
            .toList();
    }

    @PutMapping("/hr-admins/{id}/access")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<HrAdminEntry> updateHrAdminAccess(
            @PathVariable Long id,
            @RequestBody UpdateHrAccessRequest req) {
        User hr = userRepo.findByIdForUpdate(id)
            .orElseThrow(() -> new IllegalArgumentException("HR Admin account not found"));
        if (!com.hrms.service.SiteAccess.onlyRole(hr, Role.RoleName.ROLE_HR_ADMIN)) {
            throw new IllegalArgumentException("Target account is not an HR Admin");
        }
        java.time.ZoneId zone = hr.getWorksite() != null
            ? hr.getWorksite().resolvedZoneId()
            : java.time.ZoneId.of(com.hrms.config.AppAttendanceProperties.DEFAULT_TIMEZONE);
        java.time.Instant now = java.time.Instant.now();

        if (Boolean.TRUE.equals(req.getRestrictNow())) {
            hr.setAccessExpiresAt(now.minusSeconds(1));
            activityLogService.log("Super Admin restricted HR Admin access for " + hr.getEmail(), "SECURITY");
        } else if (Boolean.TRUE.equals(req.getRemoveExpiry())) {
            hr.setAccessExpiresAt(null);
            hr.setActive(true);
            activityLogService.log("Super Admin removed access expiry for HR Admin " + hr.getEmail(), "SECURITY");
        } else if (req.getExtendDays() != null) {
            if (req.getExtendDays() < 1 || req.getExtendDays() > 3650) {
                throw new IllegalArgumentException("extendDays must be between 1 and 3650");
            }
            java.time.Instant base = (hr.getAccessExpiresAt() != null && hr.getAccessExpiresAt().isAfter(now))
                ? hr.getAccessExpiresAt()
                : now;
            hr.setAccessExpiresAt(base.plus(req.getExtendDays(), java.time.temporal.ChronoUnit.DAYS));
            hr.setActive(true);
            activityLogService.log("Super Admin approved +" + req.getExtendDays() + " days for HR Admin " + hr.getEmail(), "SECURITY");
        } else if (req.getExpiresOn() != null) {
            if (req.getExpiresOn().isBefore(LocalDate.now(zone))) {
                throw new IllegalArgumentException("Expiry date cannot be in the past");
            }
            hr.setAccessExpiresAt(req.getExpiresOn().atTime(23, 59, 59).atZone(zone).toInstant());
            hr.setActive(true);
            activityLogService.log("Super Admin set HR Admin expiry to " + req.getExpiresOn() + " for " + hr.getEmail(), "SECURITY");
        } else {
            throw new IllegalArgumentException("Specify expiresOn, extendDays, removeExpiry, or restrictNow");
        }
        return ResponseEntity.ok(HrAdminEntry.from(userRepo.save(hr)));
    }

    private boolean assignable(User user) {
        return com.hrms.service.SiteAccess.onlyRole(user, Role.RoleName.ROLE_EMPLOYEE)
            || com.hrms.service.SiteAccess.onlyRole(user, Role.RoleName.ROLE_HR_ADMIN);
    }

    public record Assignment(Long id, String employeeId, String firstName, String lastName, String email,
            Role.RoleName accountType, com.hrms.dto.WorksiteSummaryResponse worksite) {
        static Assignment of(User user) {
            return new Assignment(user.getId(), user.getEmployeeId(), user.getFirstName(), user.getLastName(),
                user.getEmail(), user.getRoles().iterator().next().getName(),
                com.hrms.dto.WorksiteSummaryResponse.from(user.getWorksite()));
        }
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','SUPER_ADMIN_VIEWER')")
    @GetMapping("/users")
    public List<Assignment> listAssignable() {
        if (access.attendanceViewer()) return List.of();
        var users = access.superViewerSite()
            .map(site -> userRepo.findByWorksiteId(site.getId(), org.springframework.data.domain.Pageable.unpaged()).getContent())
            .orElseGet(userRepo::findAll);
        return users.stream().filter(this::assignable)
            .map(Assignment::of).toList();
    }

    @PreAuthorize("hasAnyRole('SUPER_ADMIN','SUPER_ADMIN_VIEWER')")
    @GetMapping("/users/unassigned")
    public ResponseEntity<List<AdminUserResponse>> listUnassignedUsers() {
        if (access.attendanceViewer()) return ResponseEntity.ok(List.of());
        return ResponseEntity.ok(
            userRepo.findByWorksiteIsNullOrderByCreatedAtDesc().stream().filter(this::assignable)
                .map(AdminUserResponse::from)
                .collect(Collectors.toList()));
    }

    @PutMapping("/users/{userId}/worksite")
    @org.springframework.transaction.annotation.Transactional
    public ResponseEntity<AdminUserResponse> assignUserWorksite(@PathVariable Long userId,
                                                                @RequestBody AssignWorksiteRequest req) {
        if (req.getWorksiteId() == null) {
            throw new IllegalArgumentException("worksiteId is required");
        }
        User user = userRepo.findByIdForUpdate(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));
        Worksite site = worksiteRepo.findById(req.getWorksiteId())
            .orElseThrow(() -> new RuntimeException("Worksite not found"));
        if (!Boolean.TRUE.equals(site.getActive())) {
            throw new IllegalArgumentException("Cannot assign user to an inactive worksite");
        }
        if (!assignable(user)) {
            throw new IllegalArgumentException("Only employee and HR accounts may be assigned");
        }
        Worksite previous = user.getWorksite();
        if ("bot.employee@example.test".equalsIgnoreCase(user.getEmail())
                || "Demo HR Worksite".equals(site.getName())
                || (previous != null && "Demo HR Worksite".equals(previous.getName()))) {
            throw new org.springframework.security.access.AccessDeniedException("Demo assignments are isolated");
        }
        user.setWorksite(site);
        User saved = userRepo.save(user);
        activityLogService.log("Actor " + access.actor().getId() + " assigned user " + saved.getId()
            + " from " + (previous == null ? "unassigned" : previous.getId()) + " to " + site.getId(), "WORKSITE");
        return ResponseEntity.ok(AdminUserResponse.from(saved));
    }

    private void validateWorksiteRequest(WorksiteRequest req) {
        if (req == null || !StringUtils.hasText(req.getName())) {
            throw new IllegalArgumentException("Worksite name is required");
        }
        validateCoordinates(req.getLatitude(), req.getLongitude());
    }

    private void validateCoordinates(Double lat, Double lng) {
        if (lat == null || lng == null || !Double.isFinite(lat) || !Double.isFinite(lng)) {
            throw new IllegalArgumentException("Valid finite latitude and longitude are required");
        }
        if (lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("Latitude must be between -90 and 90");
        }
        if (lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("Longitude must be between -180 and 180");
        }
    }

    private String resolveAndValidateTimezone(String timezone) {
        if (!StringUtils.hasText(timezone)) {
            return com.hrms.config.AppAttendanceProperties.DEFAULT_TIMEZONE;
        }
        try {
            return java.time.ZoneId.of(timezone.trim()).getId();
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid IANA worksite timezone: " + timezone);
        }
    }

    @Data
    public static class WorksiteRequest {
        private String name;
        private Double latitude;
        private Double longitude;
        private Double geofenceRadiusMeters;
        private String timezone;
        private Boolean active;
    }

    @Data
    public static class CreateHrAdminRequest {
        private String employeeId;
        private String email;
        private String password;
        private String firstName;
        private String lastName;
        private String phone;
        private String department;
        private String position;
        private String baseSalary;
        private LocalDate hireDate;
        private Long worksiteId;
        private LocalDate expiresOn;
        private Integer validDays;
    }

    @Data
    public static class UpdateHrAccessRequest {
        private LocalDate expiresOn;
        private Integer extendDays;
        private Boolean removeExpiry;
        private Boolean restrictNow;
    }

    @Data
    public static class AssignWorksiteRequest {
        private Long worksiteId;
    }
}
