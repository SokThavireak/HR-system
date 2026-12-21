package com.hrms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:M1ProvisioningTest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class M1ProvisioningTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepo;
    @Autowired private RoleRepository roleRepo;
    @Autowired private WorksiteRepository worksiteRepo;
    @Autowired private AttendanceRepository attendanceRepo;
    @Autowired private LeaveRequestRepository leaveRepo;
    @Autowired private PayrollRepository payrollRepo;
    @Autowired private PerformanceReviewRepository reviewRepo;
    @Autowired private DepartmentRepository deptRepo;
    @Autowired private TelegramAccountLinkRepository tgLinkRepo;
    @Autowired private TelegramLinkTokenRepository tgTokenRepo;
    @Autowired private PasswordEncoder passwordEncoder;

    private String superAdminToken;
    private User unassignedEmp;
    private String unassignedEmpToken;

    @BeforeEach
    void setUp() throws Exception {
        tgTokenRepo.deleteAll();
        tgLinkRepo.deleteAll();
        reviewRepo.deleteAll();
        payrollRepo.deleteAll();
        attendanceRepo.deleteAll();
        leaveRepo.deleteAll();
        deptRepo.deleteAll();
        userRepo.deleteAll();
        worksiteRepo.deleteAll();

        Role superRole = roleRepo.findByName(Role.RoleName.ROLE_SUPER_ADMIN).orElseThrow();
        Role empRole = roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow();

        userRepo.save(User.builder()
            .employeeId("500001")
            .email("super.fictional@example.test")
            .password(passwordEncoder.encode("SuperPass#2026!"))
            .firstName("Sora")
            .lastName("Super")
            .active(true)
            .roles(new HashSet<>(Set.of(superRole)))
            .build());

        unassignedEmp = userRepo.save(User.builder()
            .employeeId("500002")
            .email("unassigned.emp@example.test")
            .password(passwordEncoder.encode("EmpPass#2026!"))
            .firstName("Uma")
            .lastName("Unassigned")
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        superAdminToken = login("super.fictional@example.test", "SuperPass#2026!");
        unassignedEmpToken = login("unassigned.emp@example.test", "EmpPass#2026!");
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void superAdminCreatesWorksitesAndHrWhileHrIsScopedToOwnWorksiteAndEmployeeRole() throws Exception {
        // Invalid coordinates rejected
        mockMvc.perform(post("/api/v1/super-admin/worksites")
                .header("Authorization", "Bearer " + superAdminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "name", "Invalid Site",
                    "latitude", 95.0,
                    "longitude", 104.9
                ))))
            .andExpect(status().isBadRequest());

        // Super Admin creates two fictional worksites
        MvcResult siteARes = mockMvc.perform(post("/api/v1/super-admin/worksites")
                .header("Authorization", "Bearer " + superAdminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "name", "Riverside Campus",
                    "latitude", 11.5564,
                    "longitude", 104.9282,
                    "geofenceRadiusMeters", 100.0
                ))))
            .andExpect(status().isOk())
            .andReturn();
        long siteAId = objectMapper.readTree(siteARes.getResponse().getContentAsString()).get("id").asLong();

        MvcResult siteBRes = mockMvc.perform(post("/api/v1/super-admin/worksites")
                .header("Authorization", "Bearer " + superAdminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "name", "Harbor Annex",
                    "latitude", 11.5700,
                    "longitude", 104.9400,
                    "geofenceRadiusMeters", 100.0
                ))))
            .andExpect(status().isOk())
            .andReturn();
        long siteBId = objectMapper.readTree(siteBRes.getResponse().getContentAsString()).get("id").asLong();

        // Super Admin creates HR Admin assigned to Riverside Campus
        mockMvc.perform(post("/api/v1/super-admin/hr-admins")
                .header("Authorization", "Bearer " + superAdminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "firstName", "Hana",
                    "lastName", "Hr",
                    "email", "hana.hr@example.test",
                    "password", "HanaHr#2026!",
                    "worksiteId", siteAId
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.worksite.name").value("Riverside Campus"));

        String hrToken = login("hana.hr@example.test", "HanaHr#2026!");

        // HR Admin cannot access Super Admin endpoints
        mockMvc.perform(get("/api/v1/super-admin/worksites")
                .header("Authorization", "Bearer " + hrToken))
            .andExpect(status().isForbidden());

        // HR Admin creates normal employee -> automatically assigned to Riverside Campus
        mockMvc.perform(post("/api/v1/admin/users")
                .header("Authorization", "Bearer " + hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "firstName", "Tariq",
                    "lastName", "Employee",
                    "email", "tariq.emp@example.test",
                    "password", "Tariq#2026!",
                    "role", "ROLE_EMPLOYEE"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.worksite.id").value(siteAId))
            .andExpect(jsonPath("$.worksite.name").value("Riverside Campus"));

        // HR Admin CANNOT create another HR Admin or Super Admin
        mockMvc.perform(post("/api/v1/admin/users")
                .header("Authorization", "Bearer " + hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "firstName", "Bad",
                    "lastName", "Escalation",
                    "email", "bad.hr@example.test",
                    "password", "BadHr#2026!",
                    "role", "ROLE_HR_ADMIN"
                ))))
            .andExpect(status().isForbidden());

        // HR Admin CANNOT create employee at another site (Harbor Annex)
        mockMvc.perform(post("/api/v1/admin/users")
                .header("Authorization", "Bearer " + hrToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "firstName", "Cross",
                    "lastName", "Site",
                    "email", "cross.site@example.test",
                    "password", "Cross#2026!",
                    "role", "ROLE_EMPLOYEE",
                    "worksiteId", siteBId
                ))))
            .andExpect(status().isForbidden());

        var employee = userRepo.findByEmail("tariq.emp@example.test").orElseThrow();
        String requests = "/api/v1/admin/attendance/corrections";
        String review = "/api/v1/super-admin/corrections";
        String hr = "Bearer " + hrToken;
        String root = "Bearer " + superAdminToken;
        String legacy = "/api/v1/admin/attendance";
        for (var method : java.util.List.of(post(legacy), post(legacy + "/manual"),
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(legacy + "/1"),
                org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(legacy + "/1"))) {
            mockMvc.perform(method.header("Authorization", hr).contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isMethodNotAllowed());
        }
        org.junit.jupiter.api.Assertions.assertEquals(0, attendanceRepo.count());
        var day = java.time.LocalDate.now().minusDays(1);
        String body = objectMapper.writeValueAsString(Map.of("employeeId", employee.getEmployeeId(),
            "date", day.toString(), "start", "08:30", "end", "17:30", "reason", "Missing shift"));
        var pending = mockMvc.perform(post(requests).header("Authorization", hr)
                .contentType(MediaType.APPLICATION_JSON).content(body))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PENDING")).andReturn();
        var id = objectMapper.readTree(pending.getResponse().getContentAsString()).get("id").asLong();
        org.junit.jupiter.api.Assertions.assertTrue(attendanceRepo.findByUserIdAndDate(employee.getId(), day).isEmpty());
        String approve = review + "/" + id + "/approve";
        mockMvc.perform(post(approve).header("Authorization", hr)).andExpect(status().isForbidden());
        mockMvc.perform(post(approve).header("Authorization", root)).andExpect(status().isForbidden());
        mockMvc.perform(post(approve).header("Authorization", root).header("X-Worksite-Id", siteBId)).andExpect(status().isForbidden());
        mockMvc.perform(post(approve).header("Authorization", root).header("X-Worksite-Id", siteAId))
            .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.deciderId").isNumber()).andExpect(jsonPath("$.requesterId").isNumber());
        mockMvc.perform(post(approve).header("Authorization", root).header("X-Worksite-Id", siteAId)).andExpect(status().isConflict());
        var row = attendanceRepo.findByUserIdAndDate(employee.getId(), day).orElseThrow();
        org.junit.jupiter.api.Assertions.assertEquals(1.0, row.getOvertimeHours());
        org.junit.jupiter.api.Assertions.assertEquals("CORRECTION", row.getSource());
        mockMvc.perform(post(requests).header("Authorization", hr).contentType(MediaType.APPLICATION_JSON)
                .content(body.replace("Missing shift", " "))).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/super-admin/users/" + employee.getId() + "/revoke-telegram")
            .header("Authorization", root).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Verified recovery\"}"))
            .andExpect(status().isOk());
    }

    @Test
    void superAdminSelectsSiteAndHrCannotReadOrModifyAnotherCompany() throws Exception {
        var a = worksiteRepo.save(com.hrms.entity.Worksite.builder().name("East").latitude(1.0).longitude(2.0).build());
        var b = worksiteRepo.save(com.hrms.entity.Worksite.builder().name("West").latitude(2.0).longitude(3.0).build());
        String root = "Bearer " + superAdminToken;
        String header = "X-Worksite-Id";
        String admin = "/api/v1/admin/";
        mockMvc.perform(post("/api/v1/super-admin/hr-admins").header("Authorization", root)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of(
                    "firstName", "East", "lastName", "Manager", "email", "east@example.test",
                    "password", "East#2026!", "worksiteId", a.getId()))))
            .andExpect(status().isOk());
        String hr = "Bearer " + login("east@example.test", "East#2026!");
        mockMvc.perform(get(admin + "users").header("Authorization", root)).andExpect(status().isForbidden());
        mockMvc.perform(get(admin + "users").header("Authorization", hr).header(header, b.getId()))
            .andExpect(status().isForbidden());
        mockMvc.perform(post(admin + "users").header("Authorization", root).header(header, b.getId())
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of(
                    "firstName", "West", "lastName", "Employee", "email", "west@example.test",
                    "password", "West#2026!"))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.worksite.id").value(b.getId()));
        var west = userRepo.findByEmail("west@example.test").orElseThrow();
        var day = java.time.LocalDate.now();
        var zero = java.math.BigDecimal.ZERO;
        var pay = payrollRepo.save(com.hrms.entity.Payroll.builder().user(west).payPeriodStart(day).payPeriodEnd(day)
            .baseSalary(zero).grossSalary(zero).netSalary(zero).totalDeductions(zero).build());
        var leave = leaveRepo.save(com.hrms.entity.LeaveRequest.builder().user(west).startDate(day).endDate(day)
            .totalDays(1).leaveType(com.hrms.entity.LeaveRequest.LeaveType.IL).build());
        var review = reviewRepo.save(com.hrms.entity.PerformanceReview.builder().employee(west)
            .reviewer(userRepo.findByEmail("super.fictional@example.test").orElseThrow())
            .reviewPeriodStart(day).reviewPeriodEnd(day).build());
        for (String path : java.util.List.of("users", "leaves", "payroll", "performance")) {
            mockMvc.perform(get(admin + path).header("Authorization", root).header(header, b.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(1));
            mockMvc.perform(get(admin + path).header("Authorization", hr))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        }
        mockMvc.perform(get(admin + "dashboard/stats").header("Authorization", hr))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalEmployees").value(0))
            .andExpect(jsonPath("$.pendingLeaves").value(0));
        for (var action : java.util.List.of(delete(admin + "users/" + west.getId()),
                delete(admin + "performance/" + review.getId()), put(admin + "leaves/" + leave.getId() + "/approve"),
                get(admin + "leaves/balance/" + west.getId()), put(admin + "payroll/" + pay.getId() + "/pay"))) {
            mockMvc.perform(action.header("Authorization", hr)).andExpect(status().isForbidden());
        }
        mockMvc.perform(post(admin + "payroll/bulk-process").header("Authorization", hr)).andExpect(status().isOk());
        assertThat(payrollRepo.findById(pay.getId()).orElseThrow().getStatus()).isEqualTo(com.hrms.entity.Payroll.PayrollStatus.DRAFT);
        String dept = "{\"name\":\"Engineering\"}";
        mockMvc.perform(post(admin + "departments").header("Authorization", root).header(header, b.getId())
                .contentType(MediaType.APPLICATION_JSON).content(dept)).andExpect(status().isOk());
        mockMvc.perform(get(admin + "departments/list").header("Authorization", hr))
            .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mockMvc.perform(post(admin + "departments").header("Authorization", hr)
                .contentType(MediaType.APPLICATION_JSON).content(dept)).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/activity/recent").header("Authorization", hr))
            .andExpect(status().isOk()).andExpect(jsonPath("$[*].message",
                org.hamcrest.Matchers.not(org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.containsString("West")))));
    }

    @Test
    void publicViewersAreLimitedToTheDemoWorksite() throws Exception {
        var demo = worksiteRepo.save(com.hrms.entity.Worksite.builder()
            .name("Demo HR Worksite").latitude(1.0).longitude(2.0).build());
        var other = worksiteRepo.save(com.hrms.entity.Worksite.builder()
            .name("Other").latitude(2.0).longitude(3.0).build());
        unassignedEmp.setWorksite(other);
        userRepo.save(unassignedEmp);
        for (boolean global : new boolean[]{true, false}) {
            String email = (global ? "super" : "hr") + ".viewer@demo.example";
            var role = global ? Role.RoleName.ROLE_SUPER_ADMIN_VIEWER : Role.RoleName.ROLE_HR_VIEWER;
            var viewer = userRepo.save(User.builder().email(email).firstName("Portfolio").lastName("Viewer")
                .active(true).worksite(demo).password(passwordEncoder.encode("Test#2026!"))
                .roles(new HashSet<>(Set.of(roleRepo.findByName(role).orElseThrow()))).build());
            String token = "Bearer " + login(email, "Test#2026!");
            var read = get("/api/v1/admin/users").header("Authorization", token);
            if (global) read.header("X-Worksite-Id", demo.getId());
            mockMvc.perform(read).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
            mockMvc.perform(get("/api/v1/admin/users").header("Authorization", token)
                .header("X-Worksite-Id", other.getId())).andExpect(status().isForbidden());
            mockMvc.perform(post("/api/v1/admin/users").header("Authorization", token)
                .header("X-Worksite-Id", demo.getId())).andExpect(status().isForbidden());
            if (global) {
                mockMvc.perform(get("/api/v1/super-admin/worksites").header("Authorization", token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(demo.getId()));
                for (String path : java.util.List.of("users", "users/unassigned", "corrections"))
                    mockMvc.perform(get("/api/v1/super-admin/" + path).header("Authorization", token))
                        .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
            }
            viewer.setWorksite(null);
            userRepo.save(viewer);
            mockMvc.perform(get("/api/v1/auth/me").header("Authorization", token)).andExpect(status().isUnauthorized());
        }
    }

    @Test
    void viewersReadTheSameRecordsAndCannotChangeThem() throws Exception {
        var site = worksiteRepo.save(com.hrms.entity.Worksite.builder()
            .name("Central").latitude(1.0).longitude(2.0).build());
        unassignedEmp.setWorksite(site);
        userRepo.save(unassignedEmp);
        for (var name : Set.of(Role.RoleName.ROLE_SUPER_ADMIN_VIEWER, Role.RoleName.ROLE_HR_VIEWER)) {
            boolean global = name == Role.RoleName.ROLE_SUPER_ADMIN_VIEWER;
            String email = name.name().toLowerCase() + "@example.test";
            userRepo.save(User.builder().email(email).firstName("Private").lastName("Viewer").active(true)
                .worksite(global ? null : site).password(passwordEncoder.encode("Demo#2026!"))
                .roles(new HashSet<>(Set.of(roleRepo.findByName(name).orElseThrow()))).build());
            String token = "Bearer " + login(email, "Demo#2026!");
            for (String path : java.util.List.of("super-admin/worksites", "super-admin/users",
                    "super-admin/users/unassigned", "super-admin/corrections")) {
                var result = mockMvc.perform(get("/api/v1/" + path).header("Authorization", token));
                if (global && path.startsWith("super-admin/users")) {
                    result.andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
                } else if (global && !path.endsWith("/corrections")) {
                    String adminData = mockMvc.perform(get("/api/v1/" + path)
                        .header("Authorization", "Bearer " + superAdminToken)).andExpect(status().isOk())
                        .andReturn().getResponse().getContentAsString();
                    result.andExpect(status().isOk()).andExpect(
                        org.springframework.test.web.servlet.result.MockMvcResultMatchers.content().json(adminData, true));
                } else result.andExpect(status().isForbidden());
            }
            for (String path : java.util.List.of("admin/dashboard/stats", "admin/users", "admin/attendance",
                    "admin/attendance/corrections", "admin/departments/list", "admin/positions/list",
                    "admin/leaves", "admin/payroll", "admin/performance", "activity/recent")) {
                var request = get("/api/v1/" + path).header("Authorization", token);
                if (global) request.header("X-Worksite-Id", site.getId());
                if (global && (path.startsWith("admin/attendance") || path.endsWith("/stats") || path.equals("admin/users"))) {
                    mockMvc.perform(request).andExpect(status().isForbidden());
                    continue;
                }
                var result = mockMvc.perform(request).andExpect(status().isOk());
                if (path.equals("admin/users"))
                    result.andExpect(jsonPath("$.content[0].email").doesNotExist())
                        .andExpect(jsonPath("$.content[0].baseSalary").doesNotExist());
            }
            mockMvc.perform(get("/api/v1/admin/users").header("Authorization", token)
                .header("X-Worksite-Id", site.getId() + 10)).andExpect(status().isForbidden());
            for (var op : java.util.List.of(post("/api/v1/super-admin/hr-admins"),
                    post("/api/v1/super-admin/worksites"), put("/api/v1/super-admin/worksites/" + site.getId()),
                    post("/api/v1/super-admin/corrections/1/approve"), post("/api/v1/admin/users"),
                    put("/api/v1/admin/users/" + unassignedEmp.getId()), delete("/api/v1/admin/users/" + unassignedEmp.getId()),
                    post("/api/v1/admin/payroll/bulk-pay"), post("/api/v1/admin/attendance/corrections"),
                    put("/api/v1/admin/leaves/1/approve"), post("/api/v1/admin/performance"),
                    post("/api/v1/employee/attendance/clock-in"))) {
                if (global) op.header("X-Worksite-Id", site.getId());
                mockMvc.perform(op.header("Authorization", token).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isForbidden());
            }
        }
        assertThat(userRepo.findById(unassignedEmp.getId()).orElseThrow().getActive()).isTrue();
    }

    @Test
    void unassignedEmployeeReceivesClearMessageAndSuperAdminCanAssignWorksite() throws Exception {
        // Unassigned employee sees clear notice on /auth/me
        mockMvc.perform(get("/api/v1/auth/me")
                .header("Authorization", "Bearer " + unassignedEmpToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.worksiteAssigned").value(false))
            .andExpect(jsonPath("$.worksiteNotice").value(org.hamcrest.Matchers.containsString("not assigned to a worksite")));

        // Unassigned employee check-in rejected with clear message
        mockMvc.perform(post("/api/v1/employee/attendance/clock-in")
                .header("Authorization", "Bearer " + unassignedEmpToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "latitude", 11.5564,
                    "longitude", 104.9282,
                    "accuracyMeters", 10.0,
                    "capturedAt", Instant.now().toString()
                ))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.containsString("not assigned to a worksite")));

        // Super Admin creates a worksite, lists unassigned users, and assigns Uma
        MvcResult siteRes = mockMvc.perform(post("/api/v1/super-admin/worksites")
                .header("Authorization", "Bearer " + superAdminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "name", "North Hub",
                    "latitude", 11.5564,
                    "longitude", 104.9282
                ))))
            .andExpect(status().isOk())
            .andReturn();
        long siteId = objectMapper.readTree(siteRes.getResponse().getContentAsString()).get("id").asLong();

        String unassignedJson = mockMvc.perform(get("/api/v1/super-admin/users/unassigned")
                .header("Authorization", "Bearer " + superAdminToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode list = objectMapper.readTree(unassignedJson);
        assertThat(list.toString()).contains("unassigned.emp@example.test");

        mockMvc.perform(put("/api/v1/super-admin/users/" + unassignedEmp.getId() + "/worksite")
                .header("Authorization", "Bearer " + superAdminToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("worksiteId", siteId))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.worksite.name").value("North Hub"));
    }
}
