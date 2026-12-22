package com.hrms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.*;
import com.hrms.repository.*;
import com.hrms.security.JwtUtil;
import com.hrms.service.PayrollService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AttendanceReleaseBlockersIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired WorksiteRepository sites;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired AttendanceRepository attendanceRepo;
    @Autowired AttendanceCorrectionRepository correctionRepo;
    @Autowired OvertimeRequestRepository overtimeRepo;
    @Autowired PayrollService payrollService;
    @Autowired JwtUtil jwt;
    @Autowired ObjectMapper json;

    private User createUser(String empId, Role.RoleName role, Worksite site, BigDecimal annualSalary) {
        return users.save(User.builder()
            .employeeId(empId)
            .email(empId + "@blocker.example.test")
            .password("unused")
            .firstName("Blocker")
            .lastName(empId)
            .worksite(site)
            .baseSalary(annualSalary)
            .unusedIlPaid(true)
            .active(true)
            .roles(Set.of(roles.findByName(role).orElseThrow()))
            .build());
    }

    private String bearer(User u, Role.RoleName role) {
        return "Bearer " + jwt.generateToken(org.springframework.security.core.userdetails.User
            .withUsername(u.getEmail())
            .password("unused")
            .authorities(role.name())
            .build());
    }

    private void authenticateAs(User u, Role.RoleName role) {
        SecurityContextHolder.getContext().setAuthentication(
            new UsernamePasswordAuthenticationToken(
                u.getEmail(),
                null,
                List.of(new SimpleGrantedAuthority(role.name()))
            )
        );
    }

    @Test
    void payrollPreventsDoubleCountingAndEnforcesPendingRejectedApprovedOvertime() throws Exception {
        Worksite site = sites.save(Worksite.builder()
            .name("Payroll Blocker Site")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());

        // $19,200/yr = $1,600/mo; 160 full-time hrs -> $10.00/hr; 1.5x OT = $15.00/hr
        User empApproved = createUser("910001", Role.RoleName.ROLE_EMPLOYEE, site, new BigDecimal("19200.00"));
        User empPending = createUser("910002", Role.RoleName.ROLE_EMPLOYEE, site, new BigDecimal("19200.00"));
        User empRejected = createUser("910003", Role.RoleName.ROLE_EMPLOYEE, site, new BigDecimal("19200.00"));
        User hr = createUser("910010", Role.RoleName.ROLE_HR_ADMIN, site, new BigDecimal("24000.00"));

        String hrToken = bearer(hr, Role.RoleName.ROLE_HR_ADMIN);
        LocalDate day = LocalDate.of(2026, 12, 15);
        LocalDate periodStart = LocalDate.of(2026, 12, 1);
        LocalDate periodEnd = LocalDate.of(2026, 12, 31);

        // Seed 10.0 worked hours (8 regular + 2 excess hours) in attendance for all three employees
        for (User emp : List.of(empApproved, empPending, empRejected)) {
            attendanceRepo.save(Attendance.builder()
                .user(emp)
                .date(day)
                .clockInTime(LocalDateTime.of(2026, 12, 15, 8, 0))
                .clockOutTime(LocalDateTime.of(2026, 12, 15, 18, 0))
                .checkInWorksiteId(site.getId())
                .checkOutWorksiteId(site.getId())
                .hoursWorked(10.0)
                .overtimeHours(2.0)
                .lateMinutes(0)
                .status(Attendance.AttendanceStatus.PRESENT)
                .build());
        }

        // 1) Approved 2-hour OT request: same 2 hours appear in attendance AND approved OT -> credited ONCE ($30.00)
        String approvedBody = mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empApproved, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-15","minutes":120,"reason":"Year-end closing"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        long approvedId = json.readTree(approvedBody).get("id").asLong();
        mvc.perform(post("/api/v1/admin/overtime/" + approvedId + "/decision")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"APPROVED","note":"Verified 2h closing work","version":0}
                    """))
            .andExpect(status().isOk());

        // 2) Pending 2-hour OT request -> MUST block payroll generation
        mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empPending, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-15","minutes":120,"reason":"Pending review"}
                    """))
            .andExpect(status().isOk());

        // 3) Rejected 2-hour OT request -> MUST add $0.00 even though attendance shows 2 excess hours
        String rejectedBody = mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empRejected, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-15","minutes":120,"reason":"Unapproved stay"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        long rejectedId = json.readTree(rejectedBody).get("id").asLong();
        mvc.perform(post("/api/v1/admin/overtime/" + rejectedId + "/decision")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"REJECTED","note":"Not pre-authorized","version":0}
                    """))
            .andExpect(status().isOk());

        authenticateAs(hr, Role.RoleName.ROLE_HR_ADMIN);
        try {
            // Approved: 2h credited strictly ONCE ($1600 base + $30 OT + $0 extraSalary = $1630)
            Payroll pApproved = payrollService.calculateAndCreate(
                empApproved.getEmployeeId(), 160.0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, periodStart, periodEnd);
            assertThat(pApproved.getBaseSalary()).isEqualByComparingTo("1600.00");
            assertThat(pApproved.getExtraSalary()).isEqualByComparingTo("0.00");
            assertThat(pApproved.getOvertimeHours()).isEqualTo(2.0);
            assertThat(pApproved.getOvertimePay()).isEqualByComparingTo("30.00");
            assertThat(pApproved.getGrossSalary()).isEqualByComparingTo("1630.00");

            // Pending: blocks payroll generation
            assertThatThrownBy(() -> payrollService.calculateAndCreate(
                empPending.getEmployeeId(), 160.0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, periodStart, periodEnd))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("pending overtime");

            // Rejected: $0.00 overtime pay, $0.00 extra salary
            Payroll pRejected = payrollService.calculateAndCreate(
                empRejected.getEmployeeId(), 160.0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, periodStart, periodEnd);
            assertThat(pRejected.getOvertimeHours()).isEqualTo(0.0);
            assertThat(pRejected.getOvertimePay()).isEqualByComparingTo("0.00");
            assertThat(pRejected.getExtraSalary()).isEqualByComparingTo("0.00");
            assertThat(pRejected.getGrossSalary()).isEqualByComparingTo("1600.00");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void overtimeSupportsMultiplePeriodsAmendmentAndLinkedResubmissionInPayroll() throws Exception {
        Worksite site = sites.save(Worksite.builder()
            .name("OT Periods Site")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());

        User emp = createUser("910020", Role.RoleName.ROLE_EMPLOYEE, site, new BigDecimal("19200.00"));
        User hr = createUser("910021", Role.RoleName.ROLE_HR_ADMIN, site, new BigDecimal("24000.00"));
        String empToken = bearer(emp, Role.RoleName.ROLE_EMPLOYEE);
        String hrToken = bearer(hr, Role.RoleName.ROLE_HR_ADMIN);

        LocalDate day = LocalDate.of(2026, 12, 16);
        attendanceRepo.save(Attendance.builder()
            .user(emp)
            .date(day)
            .clockInTime(LocalDateTime.of(2026, 12, 16, 8, 0))
            .clockOutTime(LocalDateTime.of(2026, 12, 16, 21, 30))
            .checkInWorksiteId(site.getId())
            .checkOutWorksiteId(site.getId())
            .hoursWorked(12.5)
            .overtimeHours(4.5)
            .lateMinutes(0)
            .status(Attendance.AttendanceStatus.PRESENT)
            .build());

        // Overlapping periods MUST be rejected (400)
        mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-16","reason":"Overlap","periods":[{"start":"17:00","end":"18:30"},{"start":"18:00","end":"19:00"}]}
                    """))
            .andExpect(status().isBadRequest());

        // Submit initial single period (60 min)
        String rev1Raw = mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-16","reason":"Initial period","periods":[{"start":"17:00","end":"18:00"}]}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.minutes").value(60))
            .andExpect(jsonPath("$.revisionNumber").value(1))
            .andReturn().getResponse().getContentAsString();
        long rev1Id = json.readTree(rev1Raw).get("id").asLong();

        // Amend while pending: add second period 20:00-21:30 -> 60 + 90 = 150 min (excluding gap!)
        mvc.perform(put("/api/v1/employee/overtime/" + rev1Id)
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Added evening deployment","periods":[{"start":"17:00","end":"18:00"},{"start":"20:00","end":"21:30"}]}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.minutes").value(150))
            .andExpect(jsonPath("$.periods.length()").value(2));

        // Stale version from before amendment MUST be rejected (409) so pending edits require fresh review
        mvc.perform(post("/api/v1/admin/overtime/" + rev1Id + "/decision")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"APPROVED","note":"Stale review","version":0}
                    """))
            .andExpect(status().isConflict());

        mvc.perform(post("/api/v1/admin/overtime/" + rev1Id + "/decision")
                .header("Authorization", hrToken).contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"APPROVED","note":"Missing version"}
                    """))
            .andExpect(status().isConflict());

        // HR rejects rev1 with visible note
        mvc.perform(post("/api/v1/admin/overtime/" + rev1Id + "/decision")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"REJECTED","note":"Please attach ticket reference","version":1}
                    """))
            .andExpect(status().isOk());

        // Cannot amend rejected request (409)
        mvc.perform(put("/api/v1/employee/overtime/" + rev1Id)
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Try edit after reject","periods":[{"start":"17:00","end":"18:00"}]}
                    """))
            .andExpect(status().isConflict());

        // Linked resubmission after rejection -> revision 2 linked to rev1
        String rev2Raw = mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-16","reason":"Ticket #402: release + verification","periods":[{"start":"17:00","end":"18:00"},{"start":"20:00","end":"21:30"}]}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.minutes").value(150))
            .andExpect(jsonPath("$.revisionNumber").value(2))
            .andExpect(jsonPath("$.previousRequestId").value(rev1Id))
            .andReturn().getResponse().getContentAsString();
        long rev2Id = json.readTree(rev2Raw).get("id").asLong();

        // History preserves BOTH rev1 (REJECTED) and rev2 (PENDING)
        String historyRaw = mvc.perform(get("/api/v1/employee/overtime").header("Authorization", empToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode history = json.readTree(historyRaw);
        assertThat(history.size()).isEqualTo(2);

        // HR approves rev2 -> locked (cannot amend approved rev2 -> 409)
        mvc.perform(post("/api/v1/admin/overtime/" + rev2Id + "/decision")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"APPROVED","note":"Ticket #402 verified","version":0}
                    """))
            .andExpect(status().isOk());

        mvc.perform(put("/api/v1/employee/overtime/" + rev2Id)
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Try edit after approval","minutes":180}
                    """))
            .andExpect(status().isConflict());

        // Payroll credits ONLY rev2 (150 min = 2.5h * $10 * 1.50 = $37.50); rev1 rejected adds $0
        authenticateAs(hr, Role.RoleName.ROLE_HR_ADMIN);
        try {
            Payroll p = payrollService.calculateAndCreate(
                emp.getEmployeeId(), 160.0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
            assertThat(p.getOvertimeHours()).isEqualTo(2.5);
            assertThat(p.getOvertimePay()).isEqualByComparingTo("37.50");
            assertThat(p.getExtraSalary()).isEqualByComparingTo("0.00");
            assertThat(p.getGrossSalary()).isEqualByComparingTo("1637.50");
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void f3CorrectionsEnforceSeparationOfDutiesEvenForSuperAdminForwarder() throws Exception {
        Worksite site = sites.save(Worksite.builder()
            .name("F3 SoD Site")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());

        User emp = createUser("910030", Role.RoleName.ROLE_EMPLOYEE, site, new BigDecimal("19200.00"));
        User superAdminA = createUser("910031", Role.RoleName.ROLE_SUPER_ADMIN, null, new BigDecimal("36000.00"));
        User superAdminB = createUser("910032", Role.RoleName.ROLE_SUPER_ADMIN, null, new BigDecimal("36000.00"));

        LocalDate day = LocalDate.of(2026, 12, 17);
        Attendance attBefore = attendanceRepo.save(Attendance.builder()
            .user(emp)
            .date(day)
            .clockInTime(LocalDateTime.of(2026, 12, 17, 8, 30))
            .clockOutTime(LocalDateTime.of(2026, 12, 17, 17, 0))
            .checkInWorksiteId(site.getId())
            .checkOutWorksiteId(site.getId())
            .hoursWorked(8.5)
            .overtimeHours(0.5)
            .status(Attendance.AttendanceStatus.PRESENT)
            .build());

        // Employee submits correction to 08:00-17:00
        String subRaw = mvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", bearer(emp, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-17","start":"08:00","end":"17:00","reason":"GPS delayed at gate"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUBMITTED_TO_HR"))
            .andReturn().getResponse().getContentAsString();
        long correctionId = json.readTree(subRaw).get("id").asLong();

        // Super Admin A forwards the correction using selected site header
        String tokenA = bearer(superAdminA, Role.RoleName.ROLE_SUPER_ADMIN);
        mvc.perform(post("/api/v1/admin/attendance/corrections/" + correctionId + "/review")
                .header("Authorization", tokenA)
                .header("X-Worksite-Id", site.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"forward","note":"Forwarded by Super Admin A"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING"));

        AttendanceCorrection corrBeforeDecision = correctionRepo.findById(correctionId).orElseThrow();
        Long attVersionBefore = attBefore.getVersion();
        Long corrVersionBefore = corrBeforeDecision.getVersion();

        // Super Admin A attempts final approval -> MUST be denied (409) and leave both request and attendance unchanged!
        mvc.perform(post("/api/v1/super-admin/corrections/" + correctionId + "/approve")
                .header("X-Worksite-Id", site.getId())
                .header("Authorization", tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Self-approving forwarded correction"}
                    """))
            .andExpect(status().isConflict());

        // Super Admin A attempts final rejection -> MUST also be denied (409) and leave both unchanged!
        mvc.perform(post("/api/v1/super-admin/corrections/" + correctionId + "/reject")
                .header("X-Worksite-Id", site.getId())
                .header("Authorization", tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Self-rejecting forwarded correction"}
                    """))
            .andExpect(status().isConflict());

        Attendance attAfterDenied = attendanceRepo.findById(attBefore.getId()).orElseThrow();
        assertThat(attAfterDenied.getClockInTime()).isEqualTo(LocalDateTime.of(2026, 12, 17, 8, 30));
        assertThat(attAfterDenied.getClockOutTime()).isEqualTo(LocalDateTime.of(2026, 12, 17, 17, 0));
        assertThat(attAfterDenied.getHoursWorked()).isEqualTo(8.5);
        assertThat(attAfterDenied.getOvertimeHours()).isEqualTo(0.5);
        assertThat(attAfterDenied.getStatus()).isEqualTo(Attendance.AttendanceStatus.PRESENT);
        assertThat(attAfterDenied.getVersion()).isEqualTo(attVersionBefore);

        AttendanceCorrection corrAfterDenied = correctionRepo.findById(correctionId).orElseThrow();
        assertThat(corrAfterDenied.getStatus()).isEqualTo("PENDING");
        assertThat(corrAfterDenied.getHrReviewerId()).isEqualTo(superAdminA.getId());
        assertThat(corrAfterDenied.getHrReviewNote()).isEqualTo("Forwarded by Super Admin A");
        assertThat(corrAfterDenied.getDeciderId()).isNull();
        assertThat(corrAfterDenied.getDecidedAt()).isNull();
        assertThat(corrAfterDenied.getDecisionNote()).isNull();
        assertThat(corrAfterDenied.getVersion()).isEqualTo(corrVersionBefore);

        // Different authorized Super Admin B approves -> succeeds ONCE and applies correction!
        String tokenB = bearer(superAdminB, Role.RoleName.ROLE_SUPER_ADMIN);
        mvc.perform(post("/api/v1/super-admin/corrections/" + correctionId + "/approve")
                .header("X-Worksite-Id", site.getId())
                .header("Authorization", tokenB)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Independent Super Admin approval"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        Attendance attAfterApproved = attendanceRepo.findById(attBefore.getId()).orElseThrow();
        assertThat(attAfterApproved.getClockInTime()).isEqualTo(LocalDateTime.of(2026, 12, 17, 8, 0));
        assertThat(attAfterApproved.getClockOutTime()).isEqualTo(LocalDateTime.of(2026, 12, 17, 17, 0));
        assertThat(attAfterApproved.getHoursWorked()).isEqualTo(9.0);
        assertThat(attAfterApproved.getOvertimeHours()).isEqualTo(1.0);

        AttendanceCorrection corrAfterApproved = correctionRepo.findById(correctionId).orElseThrow();
        assertThat(corrAfterApproved.getStatus()).isEqualTo("APPROVED");
        assertThat(corrAfterApproved.getDeciderId()).isEqualTo(superAdminB.getId());
        assertThat(corrAfterApproved.getDecidedAt()).isNotNull();
        assertThat(corrAfterApproved.getDecisionNote()).isEqualTo("Independent Super Admin approval");

        // Repeat approval attempt -> denied (409)
        mvc.perform(post("/api/v1/super-admin/corrections/" + correctionId + "/approve")
                .header("X-Worksite-Id", site.getId())
                .header("Authorization", tokenB)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Repeat attempt"}
                    """))
            .andExpect(status().isConflict());
    }

    @Test
    void attendanceMatrixMasksRowsAndScopesCountsAndDirectAccess() throws Exception {
        Worksite a = sites.save(Worksite.builder().name("North").active(true).latitude(11.0).longitude(104.0).build());
        Worksite b = sites.save(Worksite.builder().name("South").active(true).latitude(12.0).longitude(104.0).build());
        User emp = createUser("911001", Role.RoleName.ROLE_EMPLOYEE, a, null);
        User other = createUser("911002", Role.RoleName.ROLE_EMPLOYEE, b, null);
        LocalDate day = LocalDate.of(2026,12,17);
        for (User u : List.of(emp, other)) {
            attendanceRepo.save(Attendance.builder().user(u).date(day).clockInTime(day.atTime(8,0))
                .checkInWorksiteId(u.getWorksite().getId()).clockInNote("private note")
                .hoursWorked(8.0).status(Attendance.AttendanceStatus.PRESENT).build());
            mvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", bearer(u, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-17","start":"08:00","end":"17:00","reason":"private reason"}
                    """)).andExpect(status().isOk());
        }
        String base = "/api/v1/admin/attendance";
        String global = "/api/v1/super-admin/";
        String selector = "X-Worksite-Id";
        String auth = "Authorization";
        Long foreign = correctionRepo.findBySiteIdOrderByIdDesc(b.getId()).get(0).getId();
        for (var role : List.of(Role.RoleName.ROLE_HR_VIEWER, Role.RoleName.ROLE_SUPER_ADMIN_VIEWER)) {
            boolean sup = role == Role.RoleName.ROLE_SUPER_ADMIN_VIEWER;
            String token = bearer(createUser(sup ? "911003" : "911004", role, a, null), role);
            mvc.perform(get(base).header(auth, token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].user").doesNotExist())
                .andExpect(jsonPath("$.content[0].clockInNote").doesNotExist());
            mvc.perform(get(base + "/corrections").header(auth, token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].reason").doesNotExist())
                .andExpect(jsonPath("$[0].employeeId").doesNotExist());
            String exceptions = sup ? global + "exceptions" : base + "/exceptions";
            mvc.perform(get(exceptions).header(auth, token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.counts.total").value(1))
                .andExpect(jsonPath("$.items[0].employeeName").doesNotExist())
                .andExpect(jsonPath("$.items[0].reason").doesNotExist());
            mvc.perform(get(exceptions + "/correction/" + foreign).header(auth, token)).andExpect(status().isForbidden());
            mvc.perform(get(exceptions).header(auth, token).header(selector,b.getId())).andExpect(status().isForbidden());
            mvc.perform(post(base + "/corrections").header(auth, token)).andExpect(status().isForbidden());
            mvc.perform(put(global+"users/"+emp.getId()+"/worksite").header(auth, token)).andExpect(status().isForbidden());
        }
        var role = Role.RoleName.ROLE_SUPER_ADMIN_VIEWER;
        String unassigned = bearer(createUser("911005", role, null, null), role);
        for (String path : List.of(global+"corrections",global+"exceptions",base,base+"/exceptions","/api/v1/admin/schedules")) {
            mvc.perform(get(path).header(auth,unassigned).header(selector,a.getId())).andExpect(status().isForbidden());
        }
        role = Role.RoleName.ROLE_SUPER_ADMIN;
        String root = bearer(createUser("911006", role, null, null), role);
        mvc.perform(get(global+"exceptions").header(auth,root)).andExpect(status().isForbidden());
        mvc.perform(get(global+"corrections").header(auth,root).header(selector,a.getId()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].reason").value("private reason"));
        mvc.perform(get(base+"/summary").header(auth,root).header(selector,a.getId())
            .param("userId",emp.getId().toString()).param("from",day.toString()).param("to",day.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalHoursWorked").value(8.0));
    }

    @Test
    void overtimeAuthorizationCoversAllowedAndDeniedRoleActions() throws Exception {
        Worksite siteA = sites.save(Worksite.builder()
            .name("OT Auth Site A")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .geofenceRadiusMeters(100.0)
            .build());
        Worksite siteB = sites.save(Worksite.builder()
            .name("OT Auth Site B")
            .active(true)
            .latitude(12.00)
            .longitude(104.00)
            .geofenceRadiusMeters(100.0)
            .build());

        User emp = createUser("910040", Role.RoleName.ROLE_EMPLOYEE, siteA, new BigDecimal("19200.00"));
        User hrViewer = createUser("910041", Role.RoleName.ROLE_HR_VIEWER, siteA, null);
        User superViewer = createUser("910042", Role.RoleName.ROLE_SUPER_ADMIN_VIEWER, null, null);
        User hrOther = createUser("910043", Role.RoleName.ROLE_HR_ADMIN, siteB, null);
        User superAdmin = createUser("910044", Role.RoleName.ROLE_SUPER_ADMIN, null, null);

        attendanceRepo.save(Attendance.builder().user(emp).date(LocalDate.of(2026, 12, 18))
            .clockInTime(LocalDateTime.of(2026, 12, 18, 8, 0))
            .clockOutTime(LocalDateTime.of(2026, 12, 18, 17, 0))
            .hoursWorked(9.0).checkInWorksiteId(siteA.getId()).build());

        // Allowed: employee submits own OT
        String created = mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(emp, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-18","minutes":60,"reason":"Auth matrix test"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        long otId = json.readTree(created).get("id").asLong();

        // Denied: unauthenticated -> 401
        mvc.perform(get("/api/v1/admin/overtime")).andExpect(status().isUnauthorized());
        // Denied: HR_VIEWER -> 403
        mvc.perform(get("/api/v1/admin/overtime").header("Authorization", bearer(hrViewer, Role.RoleName.ROLE_HR_VIEWER)))
            .andExpect(status().isForbidden());
        // Denied: SUPER_ADMIN_VIEWER -> 403
        mvc.perform(get("/api/v1/admin/overtime")
                .header("Authorization", bearer(superViewer, Role.RoleName.ROLE_SUPER_ADMIN_VIEWER))
                .header("X-Worksite-Id", siteA.getId()))
            .andExpect(status().isForbidden());
        // Denied: EMPLOYEE on admin queue -> 403
        mvc.perform(get("/api/v1/admin/overtime").header("Authorization", bearer(emp, Role.RoleName.ROLE_EMPLOYEE)))
            .andExpect(status().isForbidden());
        // Denied: cross-site HR_ADMIN decision -> 403
        mvc.perform(post("/api/v1/admin/overtime/" + otId + "/decision")
                .header("Authorization", bearer(hrOther, Role.RoleName.ROLE_HR_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"APPROVED","note":"Cross-site attempt","version":0}
                    """))
            .andExpect(status().isForbidden());

        // Allowed: selected-site SUPER_ADMIN reads queue and approves
        String saToken = bearer(superAdmin, Role.RoleName.ROLE_SUPER_ADMIN);
        mvc.perform(get("/api/v1/admin/overtime")
                .header("Authorization", saToken)
                .header("X-Worksite-Id", siteA.getId()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(otId));
        mvc.perform(post("/api/v1/admin/overtime/" + otId + "/decision")
                .header("Authorization", saToken)
                .header("X-Worksite-Id", siteA.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"APPROVED","note":"Approved by Super Admin for Site A","version":0}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));
    }

    @Test
    void hrPay01ReproducesClaudeDecemberCaseWithExactComponentAssertions() throws Exception {
        Worksite north = sites.save(Worksite.builder()
            .name("Claude Payroll North")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());

        // Claude's fictional December case: $12,000/yr = $1,000/mo, 8 fixture hrs -> $125/hr, 1.5x OT
        User empApproved = createUser("912001", Role.RoleName.ROLE_EMPLOYEE, north, new BigDecimal("12000.00"));
        User empRejected = createUser("912002", Role.RoleName.ROLE_EMPLOYEE, north, new BigDecimal("12000.00"));
        User empPending = createUser("912003", Role.RoleName.ROLE_EMPLOYEE, north, new BigDecimal("12000.00"));
        User empIncomplete = createUser("912004", Role.RoleName.ROLE_EMPLOYEE, north, new BigDecimal("12000.00"));
        User hr = createUser("912010", Role.RoleName.ROLE_HR_ADMIN, north, new BigDecimal("24000.00"));

        String hrToken = bearer(hr, Role.RoleName.ROLE_HR_ADMIN);
        LocalDate workday = LocalDate.of(2026, 12, 18);
        LocalDate periodStart = LocalDate.of(2026, 12, 1);
        LocalDate periodEnd = LocalDate.of(2026, 12, 31);

        // 9.5 actual hours worked (08:00-18:30 minus 1h lunch -> 9.5h; 1.5h = 90 min beyond 8h)
        Attendance approvedAtt = attendanceRepo.save(Attendance.builder()
            .user(empApproved)
            .date(workday)
            .clockInTime(LocalDateTime.of(2026, 12, 18, 8, 0))
            .clockOutTime(LocalDateTime.of(2026, 12, 18, 18, 30))
            .checkInWorksiteId(north.getId())
            .checkOutWorksiteId(north.getId())
            .hoursWorked(9.5)
            .overtimeHours(1.5)
            .lateMinutes(0)
            .status(Attendance.AttendanceStatus.PRESENT)
            .build());
        for (User emp : List.of(empRejected, empPending)) {
            attendanceRepo.save(Attendance.builder()
                .user(emp)
                .date(workday)
                .clockInTime(LocalDateTime.of(2026, 12, 18, 8, 0))
                .clockOutTime(LocalDateTime.of(2026, 12, 18, 18, 30))
                .checkInWorksiteId(north.getId())
                .checkOutWorksiteId(north.getId())
                .hoursWorked(9.5)
                .overtimeHours(1.5)
                .lateMinutes(0)
                .status(Attendance.AttendanceStatus.PRESENT)
                .build());
        }
        LocalDate shortDay = workday.minusDays(1);
        attendanceRepo.save(Attendance.builder().user(empApproved).date(shortDay)
            .clockInTime(shortDay.atTime(8, 0)).clockOutTime(shortDay.atTime(12, 0))
            .hoursWorked(4.0).checkInWorksiteId(north.getId()).build());
        mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empApproved, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-17","minutes":90,"reason":"Unsupported minutes"}
                    """))
            .andExpect(status().isConflict());
        attendanceRepo.delete(attendanceRepo.findByUserIdAndDate(empApproved.getId(), shortDay).orElseThrow());

        // Missing checkout record for empIncomplete
        attendanceRepo.save(Attendance.builder()
            .user(empIncomplete)
            .date(workday)
            .clockInTime(LocalDateTime.of(2026, 12, 18, 8, 0))
            .clockOutTime(null)
            .checkInWorksiteId(north.getId())
            .hoursWorked(0.0)
            .overtimeHours(0.0)
            .lateMinutes(0)
            .status(Attendance.AttendanceStatus.PRESENT)
            .build());

        // Approved 90-minute OT request
        long approvedOtId = json.readTree(mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empApproved, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-18","minutes":90,"reason":"December closing"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(post("/api/v1/admin/overtime/" + approvedOtId + "/decision")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"APPROVED","note":"Verified 90m closing","version":0}
                    """))
            .andExpect(status().isOk());

        // Approving OT must not mutate attendance punches or hours
        Attendance approvedAttAfterOt = attendanceRepo.findById(approvedAtt.getId()).orElseThrow();
        assertThat(approvedAttAfterOt.getClockInTime()).isEqualTo(LocalDateTime.of(2026, 12, 18, 8, 0));
        assertThat(approvedAttAfterOt.getClockOutTime()).isEqualTo(LocalDateTime.of(2026, 12, 18, 18, 30));
        assertThat(approvedAttAfterOt.getHoursWorked()).isEqualTo(9.5);

        // Rejected 90-minute OT request
        long rejectedOtId = json.readTree(mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empRejected, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-18","minutes":90,"reason":"Unapproved stay"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString()).get("id").asLong();
        mvc.perform(post("/api/v1/admin/overtime/" + rejectedOtId + "/decision")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"status":"REJECTED","note":"Not pre-approved","version":0}
                    """))
            .andExpect(status().isOk());

        // Pending 90-minute OT request
        mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empPending, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-18","minutes":90,"reason":"Awaiting review"}
                    """))
            .andExpect(status().isOk());

        // Even an approved OT request on a day with a missing checkout MUST NOT authorize pay
        mvc.perform(post("/api/v1/employee/overtime")
                .header("Authorization", bearer(empIncomplete, Role.RoleName.ROLE_EMPLOYEE))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-18","minutes":90,"reason":"Forgot checkout"}
                    """))
            .andExpect(status().isConflict());

        // Generate via REST API and verify every component so no compensating error can hide the defect
        String approvedPayrollJson = mvc.perform(post("/api/v1/admin/payroll/calculate")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"employeeId":"912001","fullTimeWorkHours":8,"taxDeduction":0,"insuranceDeduction":0,"otherDeductions":0,"payPeriodStart":"2026-12-01","payPeriodEnd":"2026-12-31"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode pApp = json.readTree(approvedPayrollJson);
        assertThat(pApp.get("baseSalary").decimalValue()).isEqualByComparingTo("1000.00");
        assertThat(pApp.get("fullTimeWorkHours").asDouble()).isEqualTo(8.0);
        assertThat(pApp.get("actualWorkHours").asDouble()).isEqualTo(9.5);
        assertThat(pApp.get("overtimeHours").asDouble()).isEqualTo(1.5);
        assertThat(pApp.get("overtimePay").decimalValue()).isEqualByComparingTo("281.25");
        assertThat(pApp.get("extraSalary").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("ilPayout").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("lateDeduction").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("outingDeduction").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("taxDeduction").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("insuranceDeduction").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("otherDeductions").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("grossSalary").decimalValue()).isEqualByComparingTo("1281.25");
        assertThat(pApp.get("totalDeductions").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pApp.get("netSalary").decimalValue()).isEqualByComparingTo("1281.25");

        // Idempotent retry returns the same payroll record without duplicating pay
        String retryPayrollJson = mvc.perform(post("/api/v1/admin/payroll/calculate")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"employeeId":"912001","fullTimeWorkHours":8,"taxDeduction":0,"insuranceDeduction":0,"otherDeductions":0,"payPeriodStart":"2026-12-01","payPeriodEnd":"2026-12-31"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode pRetry = json.readTree(retryPayrollJson);
        assertThat(pRetry.get("id").asLong()).isEqualTo(pApp.get("id").asLong());
        assertThat(pRetry.get("netSalary").decimalValue()).isEqualByComparingTo("1281.25");

        // Rejected 90 minutes -> $0 OT, $0 extraSalary, gross/net = $1,000.00
        String rejectedPayrollJson = mvc.perform(post("/api/v1/admin/payroll/calculate")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"employeeId":"912002","fullTimeWorkHours":8,"taxDeduction":0,"insuranceDeduction":0,"otherDeductions":0,"payPeriodStart":"2026-12-01","payPeriodEnd":"2026-12-31"}
                    """))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode pRej = json.readTree(rejectedPayrollJson);
        assertThat(pRej.get("baseSalary").decimalValue()).isEqualByComparingTo("1000.00");
        assertThat(pRej.get("actualWorkHours").asDouble()).isEqualTo(9.5);
        assertThat(pRej.get("overtimeHours").asDouble()).isEqualTo(0.0);
        assertThat(pRej.get("overtimePay").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pRej.get("extraSalary").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pRej.get("ilPayout").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pRej.get("lateDeduction").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pRej.get("outingDeduction").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pRej.get("grossSalary").decimalValue()).isEqualByComparingTo("1000.00");
        assertThat(pRej.get("totalDeductions").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(pRej.get("netSalary").decimalValue()).isEqualByComparingTo("1000.00");

        // Pending OT blocks generation (409)
        mvc.perform(post("/api/v1/admin/payroll/calculate")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"employeeId":"912003","fullTimeWorkHours":8,"taxDeduction":0,"insuranceDeduction":0,"otherDeductions":0,"payPeriodStart":"2026-12-01","payPeriodEnd":"2026-12-31"}
                    """))
            .andExpect(status().isConflict());

        // Missing checkout blocks generation (409) — never authorizes pay
        mvc.perform(post("/api/v1/admin/payroll/calculate")
                .header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"employeeId":"912004","fullTimeWorkHours":8,"taxDeduction":0,"insuranceDeduction":0,"otherDeductions":0,"payPeriodStart":"2026-12-01","payPeriodEnd":"2026-12-31"}
                    """))
            .andExpect(status().isConflict());
    }

    @Test
    void hrCor01MissingShiftDeniesForwarderApprovalAndRejectionAndAllowsIndependentDecision() throws Exception {
        Worksite north = sites.save(Worksite.builder()
            .name("North")
            .active(true)
            .latitude(11.55)
            .longitude(104.91)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());
        Worksite south = sites.save(Worksite.builder()
            .name("South")
            .active(true)
            .latitude(12.00)
            .longitude(104.00)
            .timezone("Asia/Phnom_Penh")
            .geofenceRadiusMeters(100.0)
            .build());

        User emp = createUser("912101", Role.RoleName.ROLE_EMPLOYEE, north, new BigDecimal("12000.00"));
        User hrNorth = createUser("912102", Role.RoleName.ROLE_HR_ADMIN, north, null);
        User hrSouth = createUser("912103", Role.RoleName.ROLE_HR_ADMIN, south, null);
        User hrViewer = createUser("912104", Role.RoleName.ROLE_HR_VIEWER, north, null);
        User superViewer = createUser("912105", Role.RoleName.ROLE_SUPER_ADMIN_VIEWER, north, null);
        User superAdminA = createUser("912106", Role.RoleName.ROLE_SUPER_ADMIN, null, null);
        User superAdminB = createUser("912107", Role.RoleName.ROLE_SUPER_ADMIN, null, null);

        String empToken = bearer(emp, Role.RoleName.ROLE_EMPLOYEE);
        String tokenA = bearer(superAdminA, Role.RoleName.ROLE_SUPER_ADMIN);
        String tokenAFreshSession = bearer(superAdminA, Role.RoleName.ROLE_SUPER_ADMIN);
        String tokenB = bearer(superAdminB, Role.RoleName.ROLE_SUPER_ADMIN);

        // Employee at North submits two missing-shift corrections (zero attendance rows exist)
        long corr1Id = json.readTree(mvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-10","start":"08:00","end":"17:00","reason":"Missing Dec 10 punch"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUBMITTED_TO_HR"))
            .andReturn().getResponse().getContentAsString()).get("id").asLong();

        long corr2Id = json.readTree(mvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"workday":"2026-12-11","start":"08:00","end":"17:00","reason":"Missing Dec 11 punch"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUBMITTED_TO_HR"))
            .andReturn().getResponse().getContentAsString()).get("id").asLong();

        // Cross-site HR (South) MUST NOT forward North's correction
        mvc.perform(post("/api/v1/admin/attendance/corrections/" + corr1Id + "/review")
                .header("Authorization", bearer(hrSouth, Role.RoleName.ROLE_HR_ADMIN))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"action":"forward","note":"Cross-site attempt"}
                    """))
            .andExpect(status().isForbidden());

        // Super Admin A selects North and forwards both pending records
        for (long cid : List.of(corr1Id, corr2Id)) {
            mvc.perform(post("/api/v1/admin/attendance/corrections/" + cid + "/review")
                    .header("Authorization", tokenA)
                    .header("X-Worksite-Id", north.getId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"action":"forward","note":"Forwarded by Super Admin A"}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDING"));
        }

        long attCountBefore = attendanceRepo.findByUserIdAndDateBetweenOrderByDateDesc(
            emp.getId(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31)).size();
        assertThat(attCountBefore).isZero();
        Long c1VersionBefore = correctionRepo.findById(corr1Id).orElseThrow().getVersion();
        Long c2VersionBefore = correctionRepo.findById(corr2Id).orElseThrow().getVersion();

        // C1: Forwarder (Super Admin A) denied on BOTH approval (record 1) and rejection (record 2),
        // including with a fresh session token, wrong site, or missing site header
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr1Id + "/approve")
                .header("Authorization", tokenAFreshSession)
                .header("X-Worksite-Id", north.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Self-approve attempt"}
                    """))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr2Id + "/reject")
                .header("Authorization", tokenAFreshSession)
                .header("X-Worksite-Id", north.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Self-reject attempt"}
                    """))
            .andExpect(status().isConflict());
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr1Id + "/approve")
                .header("Authorization", tokenA)
                .header("X-Worksite-Id", south.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Wrong site attempt"}
                    """))
            .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr1Id + "/approve")
                .header("Authorization", tokenA)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Missing site header"}
                    """))
            .andExpect(status().isForbidden());

        // C2: Deny employees, viewers, and site HR from final decisions
        for (String unauthorized : List.of(
                empToken,
                bearer(hrViewer, Role.RoleName.ROLE_HR_VIEWER),
                bearer(superViewer, Role.RoleName.ROLE_SUPER_ADMIN_VIEWER),
                bearer(hrNorth, Role.RoleName.ROLE_HR_ADMIN))) {
            mvc.perform(post("/api/v1/super-admin/corrections/" + corr1Id + "/approve")
                    .header("Authorization", unauthorized)
                    .header("X-Worksite-Id", north.getId())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"note":"Unauthorized role"}
                        """))
                .andExpect(status().isForbidden());
        }

        // Verify both requests remain PENDING with no final decision fields and attendance count is still 0
        for (var entry : List.of(java.util.Map.entry(corr1Id, c1VersionBefore), java.util.Map.entry(corr2Id, c2VersionBefore))) {
            AttendanceCorrection c = correctionRepo.findById(entry.getKey()).orElseThrow();
            assertThat(c.getStatus()).isEqualTo("PENDING");
            assertThat(c.getHrReviewerId()).isEqualTo(superAdminA.getId());
            assertThat(c.getDeciderId()).isNull();
            assertThat(c.getDecidedAt()).isNull();
            assertThat(c.getDecisionNote()).isNull();
            assertThat(c.getVersion()).isEqualTo(entry.getValue());
        }
        assertThat(attendanceRepo.findByUserIdAndDateBetweenOrderByDateDesc(
            emp.getId(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31))).isEmpty();

        // Different authorized Super Admin B completes record 1 (approve) and record 2 (reject) once
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr1Id + "/approve")
                .header("Authorization", tokenB)
                .header("X-Worksite-Id", north.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Independent approval by Super Admin B"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        // Replay on approved record 1 -> 409
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr1Id + "/approve")
                .header("Authorization", tokenB)
                .header("X-Worksite-Id", north.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Replay"}
                    """))
            .andExpect(status().isConflict());

        // Reject record 2 -> 200 OK, no attendance row written for Dec 11
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr2Id + "/reject")
                .header("Authorization", tokenB)
                .header("X-Worksite-Id", north.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Independent rejection by Super Admin B"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"));

        // Replay on rejected record 2 -> 409
        mvc.perform(post("/api/v1/super-admin/corrections/" + corr2Id + "/approve")
                .header("Authorization", tokenB)
                .header("X-Worksite-Id", north.getId())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note":"Late approve after reject"}
                    """))
            .andExpect(status().isConflict());

        // Final DB verification: exactly 1 attendance row (Dec 10), zero for Dec 11, full audit trail preserved
        List<Attendance> finalRows = attendanceRepo.findByUserIdAndDateBetweenOrderByDateDesc(
            emp.getId(), LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31));
        assertThat(finalRows).hasSize(1);
        assertThat(finalRows.get(0).getDate()).isEqualTo(LocalDate.of(2026, 12, 10));
        assertThat(finalRows.get(0).getClockInTime()).isEqualTo(LocalDateTime.of(2026, 12, 10, 8, 0));
        assertThat(finalRows.get(0).getClockOutTime()).isEqualTo(LocalDateTime.of(2026, 12, 10, 17, 0));
        assertThat(finalRows.get(0).getHoursWorked()).isEqualTo(9.0);

        AttendanceCorrection finalC1 = correctionRepo.findById(corr1Id).orElseThrow();
        assertThat(finalC1.getStatus()).isEqualTo("APPROVED");
        assertThat(finalC1.getHrReviewerId()).isEqualTo(superAdminA.getId());
        assertThat(finalC1.getDeciderId()).isEqualTo(superAdminB.getId());
        assertThat(finalC1.getDecidedAt()).isNotNull();
        assertThat(finalC1.getDecisionNote()).isEqualTo("Independent approval by Super Admin B");

        AttendanceCorrection finalC2 = correctionRepo.findById(corr2Id).orElseThrow();
        assertThat(finalC2.getStatus()).isEqualTo("REJECTED");
        assertThat(finalC2.getHrReviewerId()).isEqualTo(superAdminA.getId());
        assertThat(finalC2.getDeciderId()).isEqualTo(superAdminB.getId());
        assertThat(finalC2.getDecidedAt()).isNotNull();
        assertThat(finalC2.getDecisionNote()).isEqualTo("Independent rejection by Super Admin B");
    }
}
