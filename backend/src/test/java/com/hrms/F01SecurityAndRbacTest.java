package com.hrms;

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

import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class F01SecurityAndRbacTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private com.hrms.repository.WorksiteRepository sites;
    @Autowired private UserRepository userRepo;
    @Autowired private RoleRepository roleRepo;
    @Autowired private LeaveRequestRepository leaveRepo;
    @Autowired private AttendanceRepository attendanceRepo;
    @Autowired private PayrollRepository payrollRepo;
    @Autowired private PerformanceReviewRepository reviewRepo;
    @Autowired private DepartmentRepository deptRepo;
    @Autowired private PasswordEncoder passwordEncoder;

    private String adminToken;
    private String employeeToken;
    private User targetEmployee;

    @BeforeEach
    void setUp() throws Exception {
        reviewRepo.deleteAll();
        payrollRepo.deleteAll();
        attendanceRepo.deleteAll();
        leaveRepo.deleteAll();
        deptRepo.deleteAll();
        userRepo.deleteAll();
        sites.deleteAll();
        var site = sites.save(com.hrms.entity.Worksite.builder()
            .name("Test site").latitude(1.0).longitude(2.0).build());

        Role adminRole = roleRepo.findByName(Role.RoleName.ROLE_HR_ADMIN).orElseThrow();
        Role empRole = roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow();

        userRepo.save(User.builder().worksite(site)
            .employeeId("100001")
            .email("fiona.hr@example.test")
            .password(passwordEncoder.encode("HrPass#2026!"))
            .firstName("Fiona")
            .lastName("Admin")
            .department("Human Resources")
            .position("HR Director")
            .baseSalary(BigDecimal.valueOf(110000))
            .active(true)
            .roles(new HashSet<>(Set.of(adminRole)))
            .build());

        userRepo.save(User.builder().worksite(site)
            .employeeId("100002")
            .email("elena.emp@example.test")
            .password(passwordEncoder.encode("EmpPass#2026!"))
            .firstName("Elena")
            .lastName("Worker")
            .department("Engineering")
            .position("Engineer")
            .baseSalary(BigDecimal.valueOf(75000))
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        targetEmployee = userRepo.save(User.builder().worksite(site)
            .employeeId("100003")
            .email("marcus.target@example.test")
            .password(passwordEncoder.encode("TargetPass#2026!"))
            .firstName("Marcus")
            .lastName("Target")
            .department("Finance")
            .position("Analyst")
            .baseSalary(BigDecimal.valueOf(68000))
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        adminToken = loginAndGetToken("fiona.hr@example.test", "HrPass#2026!");
        employeeToken = loginAndGetToken("elena.emp@example.test", "EmpPass#2026!");
    }

    private String loginAndGetToken(String email, String password) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(result.getResponse().getContentAsString()).get("token").asText();
    }

    @Test
    void anonymousRequestsAreDeniedByDefaultExceptPublicAuthRoutes() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/employee/profile")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/users")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/leaves")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/activity/recent")).andExpect(status().isUnauthorized());

        long before = userRepo.count();
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isUnauthorized());
        assertThat(userRepo.count()).isEqualTo(before);
    }

    @Test
    void employeeIsDeniedAdminRoutesAndDeniedWritesPreserveOriginalAccount() throws Exception {
        String originalPasswordHash = targetEmployee.getPassword();

        mockMvc.perform(get("/api/v1/admin/users")
                .header("Authorization", "Bearer " + employeeToken))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/activity/recent")
                .header("Authorization", "Bearer " + employeeToken))
            .andExpect(status().isForbidden());

        // Denied write: attempt to escalate target account to HR_ADMIN
        mockMvc.perform(put("/api/v1/admin/users/" + targetEmployee.getId() + "/role")
                .header("Authorization", "Bearer " + employeeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"role\":\"ROLE_HR_ADMIN\"}"))
            .andExpect(status().isForbidden());

        // Denied write: attempt to deactivate target account
        mockMvc.perform(delete("/api/v1/admin/users/" + targetEmployee.getId())
                .header("Authorization", "Bearer " + employeeToken))
            .andExpect(status().isForbidden());

        // Denied write: attempt to reset target password
        mockMvc.perform(put("/api/v1/admin/users/" + targetEmployee.getId() + "/reset-password")
                .header("Authorization", "Bearer " + employeeToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"newPassword\":\"Hacked#999\"}"))
            .andExpect(status().isForbidden());

        // Verify original account is completely preserved in database
        User reloaded = userRepo.findById(targetEmployee.getId()).orElseThrow();
        assertThat(reloaded.getActive()).isTrue();
        assertThat(reloaded.getEmail()).isEqualTo("marcus.target@example.test");
        assertThat(reloaded.getPassword()).isEqualTo(originalPasswordHash);
        assertThat(reloaded.getRoles()).extracting(r -> r.getName().name()).containsExactly("ROLE_EMPLOYEE");
    }

    @Test
    void authorizedHrAdminCanAccessAdminRoutes() throws Exception {
        mockMvc.perform(get("/api/v1/admin/users")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/dashboard/stats")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/activity/recent")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk());
    }

    @Test
    void hrViewerCanReadAuthMeButIsDeniedAdminAndActivityRoutes() throws Exception {
        Role viewerRole = roleRepo.findByName(Role.RoleName.ROLE_HR_VIEWER).orElseThrow();
        userRepo.save(User.builder()
            .employeeId("100004")
            .email("vera.viewer@example.test")
            .password(passwordEncoder.encode("ViewerPass#2026!"))
            .firstName("Vera")
            .lastName("Viewer")
            .department("Human Resources")
            .position("HR Viewer")
            .baseSalary(BigDecimal.valueOf(60000))
            .active(true)
            .roles(new HashSet<>(Set.of(viewerRole)))
            .build());

        String viewerToken = loginAndGetToken("vera.viewer@example.test", "ViewerPass#2026!");

        mockMvc.perform(get("/api/v1/auth/me")
                .header("Authorization", "Bearer " + viewerToken))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/dashboard/stats")
                .header("Authorization", "Bearer " + viewerToken))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/admin/users")
                .header("Authorization", "Bearer " + viewerToken))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/activity/recent")
                .header("Authorization", "Bearer " + viewerToken))
            .andExpect(status().isForbidden());
    }
}
