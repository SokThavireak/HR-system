package com.hrms.config;

import com.hrms.entity.*;
import com.hrms.entity.Attendance.AttendanceStatus;
import com.hrms.entity.LeaveRequest.LeaveStatus;
import com.hrms.entity.LeaveRequest.LeaveType;
import com.hrms.entity.Payroll.PayrollStatus;
import com.hrms.entity.Role.RoleName;
import com.hrms.repository.*;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.*;

/**
 * Optional demo data seeder. Disabled by default and only runs when
 * app.demo-seed.enabled=true is explicitly configured.
 * Contains no embedded passwords; each demo account receives either an
 * externally supplied per-role password or a unique cryptographically random password.
 */
@Configuration
@ConditionalOnProperty(name = "app.demo-seed.enabled", havingValue = "true", matchIfMissing = false)
@Order(2)
@RequiredArgsConstructor
public class DataSeeder implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(DataSeeder.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final UserRepository userRepo;
    private final RoleRepository roleRepo;
    private final PasswordEncoder passwordEncoder;
    private final DepartmentRepository deptRepo;
    private final PositionRepository posRepo;
    private final AttendanceRepository attendanceRepo;
    private final LeaveRequestRepository leaveRepo;
    private final PayrollRepository payrollRepo;
    private final PerformanceReviewRepository reviewRepo;

    @Value("${app.demo-seed.reset-db:false}")
    private boolean resetDb;

    @Value("${app.demo-seed.admin-password:}")
    private String configuredAdminPassword;

    @Value("${app.demo-seed.viewer-password:}")
    private String configuredViewerPassword;

    @Value("${app.demo-seed.employee-password:}")
    private String configuredEmployeePassword;

    @Override
    public void run(String... args) {
        if (resetDb) {
            log.warn("[DataSeeder] Resetting demo tables because app.demo-seed.reset-db=true");
            attendanceRepo.deleteAll();
            reviewRepo.deleteAll();
            payrollRepo.deleteAll();
            leaveRepo.deleteAll();
            userRepo.deleteAll();
        }

        Role employeeRole = roleRepo.findByName(RoleName.ROLE_EMPLOYEE).orElseThrow();
        Role adminRole = roleRepo.findByName(RoleName.ROLE_HR_ADMIN).orElseThrow();
        Role viewerRole = roleRepo.findByName(RoleName.ROLE_HR_VIEWER).orElseThrow();

        String maxExisting = userRepo.findMaxEmployeeId();
        long startCounter = (maxExisting != null && maxExisting.matches("\\d+")) ? Long.parseLong(maxExisting) : 0L;
        User.initCounter(startCounter);

        // 1. Seed Demo Admin (distinct password, never logged)
        User adminUser = userRepo.findByEmail("admin@hrms.local").orElseGet(() -> {
            String rawPassword = resolvePassword(configuredAdminPassword);
            User admin = User.builder()
                .employeeId(userRepo.existsByEmployeeId("000001") ? null : "000001")
                .email("admin@hrms.local")
                .password(passwordEncoder.encode(rawPassword))
                .firstName("Admin")
                .lastName("User")
                .phone("+1-555-0100")
                .department("Human Resources")
                .position("HR Manager")
                .baseSalary(BigDecimal.valueOf(100000))
                .hireDate(LocalDate.of(2022, 1, 1))
                .active(true)
                .ilLeaveEntitlement(18)
                .sickLeaveEntitlement(7)
                .specialLeaveEntitlement(0)
                .roles(new HashSet<>(Set.of(adminRole)))
                .build();
            return userRepo.save(admin);
        });

        // 2. Seed Demo Viewer (distinct password)
        userRepo.findByEmail("viewer@hrms.local").orElseGet(() -> {
            String rawPassword = resolvePassword(configuredViewerPassword);
            User viewer = User.builder()
                .employeeId(userRepo.existsByEmployeeId("999999") ? null : "999999")
                .email("viewer@hrms.local")
                .password(passwordEncoder.encode(rawPassword))
                .firstName("Viewer")
                .lastName("User")
                .phone("+1-555-0101")
                .department("Human Resources")
                .position("HR Viewer")
                .baseSalary(BigDecimal.valueOf(50000))
                .hireDate(LocalDate.of(2023, 1, 1))
                .active(true)
                .ilLeaveEntitlement(18)
                .sickLeaveEntitlement(7)
                .specialLeaveEntitlement(0)
                .roles(new HashSet<>(Set.of(viewerRole)))
                .build();
            return userRepo.save(viewer);
        });

        // 3. Seed Demo Employee (distinct password)
        userRepo.findByEmail("employee@hrms.local").orElseGet(() -> {
            String rawPassword = resolvePassword(configuredEmployeePassword);
            User emp = User.builder()
                .employeeId(userRepo.existsByEmployeeId("888888") ? null : "888888")
                .email("employee@hrms.local")
                .password(passwordEncoder.encode(rawPassword))
                .firstName("Demo")
                .lastName("Employee")
                .phone("+1-555-0200")
                .department("Engineering")
                .position("Software Engineer")
                .baseSalary(BigDecimal.valueOf(60000))
                .hireDate(LocalDate.of(2023, 6, 1))
                .active(true)
                .ilLeaveEntitlement(18)
                .sickLeaveEntitlement(7)
                .specialLeaveEntitlement(0)
                .roles(new HashSet<>(Set.of(employeeRole)))
                .build();
            return userRepo.save(emp);
        });

        // 4. Seed Departments (idempotent)
        Map<Integer, Department> departments = new HashMap<>();
        String[][] deptData = {
            {"Engineering", "Software development, DevOps, and QA"},
            {"Marketing", "Brand, content, SEO, and social media"},
            {"Finance", "Accounting, payroll, and financial planning"},
            {"Human Resources", "Recruitment, employee relations, and HR ops"},
            {"Sales", "Revenue generation and client relations"},
        };
        for (int i = 0; i < deptData.length; i++) {
            final int idx = i;
            Department d = deptRepo.findByName(deptData[i][0]).orElseGet(() ->
                deptRepo.save(Department.builder()
                    .name(deptData[idx][0])
                    .description(deptData[idx][1])
                    .build()));
            departments.put(i + 1, d);
        }

        // 5. Seed Positions (idempotent)
        Object[][] posData = {
            {"Senior Software Engineer", "Lead developer for core platform", 1, 90000, 120000},
            {"Software Engineer", "Full-stack development", 1, 65000, 90000},
            {"Marketing Manager", "Marketing strategy and campaigns", 2, 70000, 95000},
            {"Financial Analyst", "Budget analysis and forecasting", 3, 52000, 72000},
            {"HR Manager", "HR strategy and people operations", 4, 68000, 95000},
            {"Account Executive", "Key account management", 5, 55000, 80000},
        };
        for (int i = 0; i < posData.length; i++) {
            Department dept = departments.get((int) posData[i][2]);
            final int idx = i;
            posRepo.findByTitleAndDepartmentId((String) posData[i][0], dept.getId()).orElseGet(() ->
                posRepo.save(Position.builder()
                    .title((String) posData[idx][0])
                    .description((String) posData[idx][1])
                    .department(dept)
                    .minSalary(BigDecimal.valueOf((int) posData[idx][3]))
                    .maxSalary(BigDecimal.valueOf((int) posData[idx][4]))
                    .build()));
        }

        // 6. Seed Fictional Demo Employees (each with its own unique random password)
        Object[][] empData = {
            {"sophia.chen@hrms.local", "Sophia", "Chen", "+1-555-0201", 1, 1, 95000, "2023-01-09"},
            {"marcus.johnson@hrms.local", "Marcus", "Johnson", "+1-555-0202", 1, 2, 75000, "2023-04-17"},
            {"emily.wang@hrms.local", "Emily", "Wang", "+1-555-0207", 2, 3, 80000, "2022-11-01"},
            {"fatima.hassan@hrms.local", "Fatima", "Hassan", "+1-555-0213", 3, 4, 62000, "2023-11-20"},
            {"anna.mueller@hrms.local", "Anna", "Mueller", "+1-555-0214", 4, 5, 78000, "2022-06-01"},
            {"sara.dupont@hrms.local", "Sara", "Dupont", "+1-555-0218", 5, 6, 65000, "2023-03-22"},
        };

        List<User> seededEmployees = new ArrayList<>();
        for (int i = 0; i < empData.length; i++) {
            final int empIdx = i;
            final Object[] e = empData[i];
            final int deptIdx = (int) e[4];
            final int posIdx = (int) e[5];
            User user = userRepo.findByEmail((String) e[0]).orElseGet(() -> {
                String desiredEmpId = String.format("%06d", empIdx + 2);
                if (userRepo.existsByEmployeeId(desiredEmpId)) {
                    desiredEmpId = null;
                }
                User u = User.builder()
                    .employeeId(desiredEmpId)
                    .email((String) e[0])
                    .password(passwordEncoder.encode(generateUniqueRandomPassword()))
                    .firstName((String) e[1])
                    .lastName((String) e[2])
                    .phone((String) e[3])
                    .department(deptData[deptIdx - 1][0])
                    .position((String) posData[posIdx - 1][0])
                    .baseSalary(BigDecimal.valueOf((Integer) e[6]))
                    .hireDate(LocalDate.parse((String) e[7]))
                    .active(true)
                    .ilLeaveEntitlement(18)
                    .sickLeaveEntitlement(7)
                    .specialLeaveEntitlement(0)
                    .roles(new HashSet<>(Set.of(employeeRole)))
                    .build();
                return userRepo.save(u);
            });
            seededEmployees.add(user);
        }

        // 7. Seed Sample Attendance, Payroll, Reviews, and Leaves (idempotent)
        LocalDate today = LocalDate.now();
        LocalDate monthStart = today.withDayOfMonth(1);
        LocalDate monthEnd = today.withDayOfMonth(today.lengthOfMonth());
        LocalDate sampleDay = monthStart;

        for (User u : seededEmployees) {
            if (!attendanceRepo.existsByUserIdAndDate(u.getId(), sampleDay)) {
                attendanceRepo.save(Attendance.builder()
                    .user(u)
                    .date(sampleDay)
                    .clockInTime(LocalDateTime.of(sampleDay, LocalTime.of(9, 0)))
                    .clockOutTime(LocalDateTime.of(sampleDay, LocalTime.of(17, 0)))
                    .status(AttendanceStatus.PRESENT)
                    .hoursWorked(8.0)
                    .overtimeHours(0.0)
                    .lateMinutes(0)
                    .build());
            }

            if (payrollRepo.findByUserIdAndPayPeriodStartAndPayPeriodEnd(u.getId(), monthStart, monthEnd).isEmpty()) {
                BigDecimal base = u.getBaseSalary().divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);
                BigDecimal tax = base.multiply(BigDecimal.valueOf(0.15)).setScale(2, RoundingMode.HALF_UP);
                BigDecimal insurance = base.multiply(BigDecimal.valueOf(0.04)).setScale(2, RoundingMode.HALF_UP);
                BigDecimal totalDed = tax.add(insurance);
                payrollRepo.save(Payroll.builder()
                    .user(u)
                    .payPeriodStart(monthStart)
                    .payPeriodEnd(monthEnd)
                    .baseSalary(base)
                    .fullTimeWorkHours(160.0)
                    .actualWorkHours(160.0)
                    .overtimeHours(0.0)
                    .overtimePay(BigDecimal.ZERO)
                    .extraSalary(BigDecimal.ZERO)
                    .lateDeduction(BigDecimal.ZERO)
                    .lateMinutes(0)
                    .taxDeduction(tax)
                    .insuranceDeduction(insurance)
                    .otherDeductions(BigDecimal.ZERO)
                    .grossSalary(base)
                    .totalDeductions(totalDed)
                    .netSalary(base.subtract(totalDed))
                    .status(PayrollStatus.DRAFT)
                    .build());
            }

            LocalDate reviewStart = LocalDate.of(2025, 1, 1);
            LocalDate reviewEnd = LocalDate.of(2025, 6, 30);
            if (!reviewRepo.existsByEmployeeIdAndReviewPeriodStartAndReviewPeriodEnd(u.getId(), reviewStart, reviewEnd)) {
                reviewRepo.save(PerformanceReview.builder()
                    .employee(u)
                    .reviewer(adminUser)
                    .reviewPeriodStart(reviewStart)
                    .reviewPeriodEnd(reviewEnd)
                    .qualityScore(4)
                    .productivityScore(4)
                    .communicationScore(4)
                    .teamworkScore(4)
                    .punctualityScore(4)
                    .overallScore(4.0)
                    .feedback("Consistent demo performance.")
                    .goals("Continue steady delivery.")
                    .build());
            }
        }

        if (leaveRepo.count() == 0 && !seededEmployees.isEmpty()) {
            leaveRepo.save(LeaveRequest.builder()
                .user(seededEmployees.get(0))
                .leaveType(LeaveType.IL)
                .startDate(today.plusDays(5))
                .endDate(today.plusDays(7))
                .totalDays(3)
                .reason("Demo planned vacation")
                .status(LeaveStatus.PENDING)
                .build());
        }

        log.info("[DataSeeder] Optional demo dataset initialized (users={})", userRepo.count());
    }

    private String resolvePassword(String configuredPassword) {
        if (StringUtils.hasText(configuredPassword)) {
            return configuredPassword;
        }
        return generateUniqueRandomPassword();
    }

    private String generateUniqueRandomPassword() {
        byte[] bytes = new byte[24];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
