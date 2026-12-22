package com.hrms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.*;
import com.hrms.repository.*;
import com.hrms.security.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.Set;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class OvertimeIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired com.hrms.service.AttendanceService attendance;
    @Autowired Clock clock;
    @Autowired WorksiteRepository sites;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired AttendanceRepository attendanceRepo;
    @Autowired PayrollRepository payrollRepo;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;

    private String token(String id, Role.RoleName role, Worksite site) {
        User u = users.save(User.builder().employeeId(id).email(id+"@ot.example.test")
            .password("unused").firstName("Shift").lastName("Test").worksite(site)
            .active(true).roles(Set.of(roles.findByName(role).orElseThrow())).build());
        return "Bearer " + jwt.generateToken(org.springframework.security.core.userdetails.User
            .withUsername(u.getEmail()).password("unused").authorities(role.name()).build());
    }

    @Test
    void cutoffChoice() {
        Instant end = Instant.parse("2026-12-19T06:00:00Z");
        Attendance row = Attendance.builder().clockInTime(LocalDateTime.parse("2026-12-18T22:00"))
            .scheduledEndAt(end).graceMinutes(30).build();
        Instant due = end.plusSeconds(1800);
        assertThat(row.isOverdueAt(due)).isFalse();
        assertThat(row.isOverdueAt(due.plusNanos(1))).isTrue();
        row.setCutoffInclusive(true);
        assertThat(row.isOverdueAt(due.minusNanos(1))).isFalse();
        assertThat(row.isOverdueAt(due)).isTrue();
    }

    @Test
    void scheduleChoiceTravelsToPunch() throws Exception {
        Worksite site = sites.save(Worksite.builder().name("Overnight").active(true)
            .latitude(11.0).longitude(104.0).timezone("Asia/Phnom_Penh").geofenceRadiusMeters(100.0).build());
        token("880005", Role.RoleName.ROLE_EMPLOYEE, site);
        String hr = token("880006", Role.RoleName.ROLE_HR_ADMIN, site);
        LocalDateTime start = LocalDateTime.ofInstant(clock.instant(), site.resolvedZoneId())
            .withNano(0).withSecond(0);
        LocalDateTime end = start.plusHours(8);
        mvc.perform(post("/api/v1/admin/schedules").header("Authorization", hr)
            .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of(
                "employeeId", "880005", "startDate", start.toLocalDate(), "startTime", start.toLocalTime(),
                "endDate", end.toLocalDate(), "endTime", end.toLocalTime(),
                "graceMinutes", 30, "cutoffInclusive", true))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.cutoffInclusive").value(true));
        Attendance row = attendance.clockIn(users.findByEmployeeId("880005").orElseThrow().getId(),
            com.hrms.dto.LocationAttendanceRequest.builder().latitude(11.0).longitude(104.0)
                .accuracyMeters(5.0).capturedAt(clock.instant()).idempotencyKey("ot-test-00000001").build(), "WEB");
        assertThat(row.isOverdueAt(end.atZone(site.resolvedZoneId()).toInstant().plusSeconds(1800))).isTrue();
    }

    @Test
    void siteReviewAndEmployeeHistory() throws Exception {
        Worksite a = sites.save(Worksite.builder().name("OT North").active(true)
            .latitude(11.0).longitude(104.0).geofenceRadiusMeters(100.0).build());
        Worksite b = sites.save(Worksite.builder().name("OT South").active(true)
            .latitude(12.0).longitude(104.0).geofenceRadiusMeters(100.0).build());
        String employee = token("880001", Role.RoleName.ROLE_EMPLOYEE, a);
        String hr = token("880002", Role.RoleName.ROLE_HR_ADMIN, a);
        String other = token("880003", Role.RoleName.ROLE_HR_ADMIN, b);
        String viewer = token("880004", Role.RoleName.ROLE_HR_VIEWER, a);

        // Seed recorded attendance and payroll before approving overtime
        User empUser = users.findByEmployeeId("880001").orElseThrow();
        Attendance attBefore = attendanceRepo.save(Attendance.builder()
            .user(empUser).date(LocalDate.of(2026, 12, 18))
            .clockInTime(LocalDateTime.of(2026, 12, 18, 22, 0))
            .clockOutTime(LocalDateTime.of(2026, 12, 19, 6, 0))
            .scheduledEndAt(LocalDateTime.of(2026, 12, 19, 4, 30).atZone(a.resolvedZoneId()).toInstant())
            .hoursWorked(8.0).overtimeHours(0.0).status(Attendance.AttendanceStatus.PRESENT).build());
        Payroll payBefore = payrollRepo.save(Payroll.builder()
            .user(empUser)
            .payPeriodStart(LocalDate.of(2026, 12, 1))
            .payPeriodEnd(LocalDate.of(2026, 12, 31))
            .baseSalary(new java.math.BigDecimal("1000.00"))
            .grossSalary(new java.math.BigDecimal("1000.00"))
            .totalDeductions(java.math.BigDecimal.ZERO)
            .overtimePay(java.math.BigDecimal.ZERO)
            .netSalary(new java.math.BigDecimal("1000.00"))
            .status(Payroll.PayrollStatus.DRAFT).build());
        long payrollCountBefore = payrollRepo.count();

        String body = mvc.perform(post("/api/v1/employee/overtime").header("Authorization", employee)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"workday":"2026-12-18","minutes":90,"reason":"Inventory"}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING"))
            .andReturn().getResponse().getContentAsString();

        // Multiple overtime periods on the same workday are rejected (one request per employee per workday)
        mvc.perform(post("/api/v1/employee/overtime").header("Authorization", employee)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"workday":"2026-12-18","minutes":30,"reason":"Second period same day"}
                """)).andExpect(status().isConflict());

        String queue = "/api/v1/admin/overtime";
        String url = queue + "/" + json.readTree(body).get("id").asLong() + "/decision";
        String decision = """
            {"status":"APPROVED","note":"Inventory confirmed","version":0}
            """;
        mvc.perform(get(queue).header("Authorization", viewer)).andExpect(status().isForbidden());
        mvc.perform(get(queue).header("Authorization", other)).andExpect(jsonPath("$").isEmpty());
        mvc.perform(post(url).header("Authorization", other).contentType(MediaType.APPLICATION_JSON)
            .content(decision)).andExpect(status().isForbidden());
        mvc.perform(post(url).header("Authorization", hr).contentType(MediaType.APPLICATION_JSON)
            .content(decision)).andExpect(status().isOk());
        mvc.perform(post(url).header("Authorization", hr).contentType(MediaType.APPLICATION_JSON)
            .content(decision)).andExpect(status().isConflict());
        mvc.perform(get("/api/v1/employee/overtime").header("Authorization", employee))
            .andExpect(jsonPath("$[0].status").value("APPROVED"))
            .andExpect(jsonPath("$[0].decisionNote").value("Inventory confirmed"));

        // Approving overtime MUST leave both recorded attendance and payroll unchanged
        Attendance attAfter = attendanceRepo.findById(attBefore.getId()).orElseThrow();
        assertThat(attAfter.getHoursWorked()).isEqualTo(8.0);
        assertThat(attAfter.getOvertimeHours()).isEqualTo(0.0);
        Payroll payAfter = payrollRepo.findById(payBefore.getId()).orElseThrow();
        assertThat(payAfter.getOvertimePay()).isEqualByComparingTo(java.math.BigDecimal.ZERO);
        assertThat(payAfter.getNetSalary()).isEqualByComparingTo(new java.math.BigDecimal("1000.00"));
        assertThat(payrollRepo.count()).isEqualTo(payrollCountBefore);
    }
}
