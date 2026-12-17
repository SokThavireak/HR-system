package com.hrms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.*;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class F02ResponseDtoSerializationTest {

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
    private String empToken;
    private User emp;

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

        User admin = userRepo.save(User.builder().worksite(site)
            .employeeId("200001")
            .email("nadia.hr@example.test")
            .password(passwordEncoder.encode("NadiaHr#2026!"))
            .firstName("Nadia")
            .lastName("Boss")
            .department("Human Resources")
            .position("HR Manager")
            .baseSalary(BigDecimal.valueOf(105000))
            .active(true)
            .roles(new HashSet<>(Set.of(adminRole)))
            .build());

        emp = userRepo.save(User.builder().worksite(site)
            .employeeId("200002")
            .email("owen.dev@example.test")
            .password(passwordEncoder.encode("OwenDev#2026!"))
            .firstName("Owen")
            .lastName("Developer")
            .department("Engineering")
            .position("Software Engineer")
            .baseSalary(BigDecimal.valueOf(82000))
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        leaveRepo.save(LeaveRequest.builder()
            .user(emp)
            .leaveType(LeaveRequest.LeaveType.IL)
            .startDate(LocalDate.now().plusDays(3))
            .endDate(LocalDate.now().plusDays(4))
            .totalDays(2)
            .reason("Fictional trip")
            .status(LeaveRequest.LeaveStatus.PENDING)
            .build());

        attendanceRepo.save(Attendance.builder()
            .user(emp)
            .date(LocalDate.now())
            .clockInTime(LocalDateTime.now().minusHours(2))
            .status(Attendance.AttendanceStatus.PRESENT)
            .hoursWorked(2.0)
            .build());

        payrollRepo.save(Payroll.builder()
            .user(emp)
            .payPeriodStart(LocalDate.now().withDayOfMonth(1))
            .payPeriodEnd(LocalDate.now().withDayOfMonth(LocalDate.now().lengthOfMonth()))
            .baseSalary(BigDecimal.valueOf(6800))
            .grossSalary(BigDecimal.valueOf(6800))
            .totalDeductions(BigDecimal.valueOf(1000))
            .netSalary(BigDecimal.valueOf(5800))
            .status(Payroll.PayrollStatus.DRAFT)
            .build());

        reviewRepo.save(PerformanceReview.builder()
            .employee(emp)
            .reviewer(admin)
            .reviewPeriodStart(LocalDate.of(2025, 1, 1))
            .reviewPeriodEnd(LocalDate.of(2025, 6, 30))
            .qualityScore(5)
            .overallScore(5.0)
            .feedback("Great work")
            .build());

        deptRepo.save(Department.builder().worksiteId(site.getId())
            .name("Engineering")
            .description("Core platform")
            .head(admin)
            .build());

        adminToken = login("nadia.hr@example.test", "NadiaHr#2026!");
        empToken = login("owen.dev@example.test", "OwenDev#2026!");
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
    void directUserResponsesExcludePasswordHashesAndReturnExpectedFields() throws Exception {
        String meBody = mockMvc.perform(get("/api/v1/auth/me")
                .header("Authorization", "Bearer " + empToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertNoPasswordLeak(meBody);
        JsonNode meJson = objectMapper.readTree(meBody);
        assertThat(meJson.get("email").asText()).isEqualTo("owen.dev@example.test");
        assertThat(meJson.has("roles")).isTrue();

        String profileBody = mockMvc.perform(get("/api/v1/employee/profile")
                .header("Authorization", "Bearer " + empToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertNoPasswordLeak(profileBody);

        String adminUsersBody = mockMvc.perform(get("/api/v1/admin/users")
                .header("Authorization", "Bearer " + adminToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertNoPasswordLeak(adminUsersBody);
        JsonNode firstUser = objectMapper.readTree(adminUsersBody).get("content").get(0);
        assertThat(firstUser.has("baseSalary")).isTrue();
    }

    @Test
    void nestedUserObjectsExcludePasswordHashesAndSensitiveFields() throws Exception {
        String[] adminEndpoints = {
            "/api/v1/admin/leaves?status=PENDING",
            "/api/v1/admin/attendance",
            "/api/v1/admin/payroll",
            "/api/v1/admin/performance",
            "/api/v1/admin/departments/list"
        };
        for (String endpoint : adminEndpoints) {
            String body = mockMvc.perform(get(endpoint)
                    .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
            assertNoPasswordLeak(body);
        }

        String empLeavesBody = mockMvc.perform(get("/api/v1/employee/leaves")
                .header("Authorization", "Bearer " + empToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        assertNoPasswordLeak(empLeavesBody);
        JsonNode nestedUser = objectMapper.readTree(empLeavesBody).get(0).get("user");
        assertThat(nestedUser.get("email").asText()).isEqualTo("owen.dev@example.test");
        assertThat(nestedUser.has("password")).isFalse();
        assertThat(nestedUser.has("baseSalary")).isFalse();
    }

    private void assertNoPasswordLeak(String jsonBody) {
        assertThat(jsonBody).doesNotContain("\"password\"");
        assertThat(jsonBody).doesNotContain("$2a$");
        assertThat(jsonBody).doesNotContain("$2b$");
    }
}
