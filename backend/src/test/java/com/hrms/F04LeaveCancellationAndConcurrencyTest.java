package com.hrms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.entity.LeaveRequest;
import com.hrms.entity.LeaveRequest.LeaveStatus;
import com.hrms.entity.LeaveRequest.LeaveType;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.repository.*;
import com.hrms.service.LeaveService;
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
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class F04LeaveCancellationAndConcurrencyTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepo;
    @Autowired private RoleRepository roleRepo;
    @Autowired private LeaveRequestRepository leaveRepo;
    @Autowired private AttendanceRepository attendanceRepo;
    @Autowired private PayrollRepository payrollRepo;
    @Autowired private PerformanceReviewRepository reviewRepo;
    @Autowired private DepartmentRepository deptRepo;
    @Autowired private LeaveService leaveService;
    @Autowired private PasswordEncoder passwordEncoder;

    @Autowired private com.hrms.repository.WorksiteRepository sites;
    private User alice;
    private User bob;
    private User hrAdmin;
    private String aliceToken;
    private String bobToken;
    private String hrToken;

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

        Role empRole = roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow();
        Role adminRole = roleRepo.findByName(Role.RoleName.ROLE_HR_ADMIN).orElseThrow();

        alice = userRepo.save(User.builder().worksite(site)
            .employeeId("300001")
            .email("alice.fictional@example.test")
            .password(passwordEncoder.encode("Alice#2026!"))
            .firstName("Alice")
            .lastName("Fictional")
            .department("Engineering")
            .position("Engineer")
            .baseSalary(BigDecimal.valueOf(70000))
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        bob = userRepo.save(User.builder().worksite(site)
            .employeeId("300002")
            .email("bob.fictional@example.test")
            .password(passwordEncoder.encode("Bob#2026!"))
            .firstName("Bob")
            .lastName("Fictional")
            .department("Design")
            .position("Designer")
            .baseSalary(BigDecimal.valueOf(68000))
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        hrAdmin = userRepo.save(User.builder().worksite(site)
            .employeeId("300003")
            .email("claire.hr@example.test")
            .password(passwordEncoder.encode("Claire#2026!"))
            .firstName("Claire")
            .lastName("HR")
            .department("Human Resources")
            .position("HR Manager")
            .baseSalary(BigDecimal.valueOf(95000))
            .active(true)
            .roles(new HashSet<>(Set.of(adminRole)))
            .build());

        aliceToken = login("alice.fictional@example.test", "Alice#2026!");
        bobToken = login("bob.fictional@example.test", "Bob#2026!");
        hrToken = login("claire.hr@example.test", "Claire#2026!");
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private Long createPendingLeaveForAlice() {
        return leaveRepo.save(LeaveRequest.builder()
            .user(alice)
            .leaveType(LeaveType.IL)
            .startDate(LocalDate.now().plusDays(10))
            .endDate(LocalDate.now().plusDays(11))
            .totalDays(2)
            .reason("Fictional leave request")
            .status(LeaveStatus.PENDING)
            .build()).getId();
    }

    @Test
    void employeeCancellationPersistsAcrossRefreshAndRejectsRepeatAttempt() throws Exception {
        Long leaveId = createPendingLeaveForAlice();

        // Cancel as owner (Alice)
        mockMvc.perform(delete("/api/v1/employee/leaves/" + leaveId)
                .header("Authorization", "Bearer " + aliceToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Verify persistence after refresh (GET /employee/leaves + direct DB read)
        String refreshed = mockMvc.perform(get("/api/v1/employee/leaves")
                .header("Authorization", "Bearer " + aliceToken))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        JsonNode list = objectMapper.readTree(refreshed);
        assertThat(list.get(0).get("status").asText()).isEqualTo("CANCELLED");
        assertThat(leaveRepo.findById(leaveId).orElseThrow().getStatus()).isEqualTo(LeaveStatus.CANCELLED);

        // Repeat cancellation returns 409 Conflict and preserves CANCELLED state
        mockMvc.perform(delete("/api/v1/employee/leaves/" + leaveId)
                .header("Authorization", "Bearer " + aliceToken))
            .andExpect(status().isConflict());
        assertThat(leaveRepo.findById(leaveId).orElseThrow().getStatus()).isEqualTo(LeaveStatus.CANCELLED);

        // HR cannot approve an already-cancelled leave
        mockMvc.perform(put("/api/v1/admin/leaves/" + leaveId + "/approve")
                .header("Authorization", "Bearer " + hrToken))
            .andExpect(status().isConflict());
    }

    @Test
    void anotherEmployeeIsDeniedCancellingSomeoneElsesLeave() throws Exception {
        Long leaveId = createPendingLeaveForAlice();

        mockMvc.perform(delete("/api/v1/employee/leaves/" + leaveId)
                .header("Authorization", "Bearer " + bobToken))
            .andExpect(status().isForbidden());

        // Original leave remains PENDING
        assertThat(leaveRepo.findById(leaveId).orElseThrow().getStatus()).isEqualTo(LeaveStatus.PENDING);
    }

    @Test
    void employeeCannotCancelApprovedLeave() throws Exception {
        Long leaveId = createPendingLeaveForAlice();

        mockMvc.perform(put("/api/v1/admin/leaves/" + leaveId + "/approve")
                .header("Authorization", "Bearer " + hrToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        mockMvc.perform(delete("/api/v1/employee/leaves/" + leaveId)
                .header("Authorization", "Bearer " + aliceToken))
            .andExpect(status().isConflict());

        assertThat(leaveRepo.findById(leaveId).orElseThrow().getStatus()).isEqualTo(LeaveStatus.APPROVED);
    }

    @Test
    void overlappingHrApprovalAndEmployeeCancellationReachConsistentFinalState() throws Exception {
        Long leaveId = createPendingLeaveForAlice();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Future<String> cancelResult = pool.submit(() -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                leaveService.cancelByEmployee(leaveId, alice.getId());
                return "CANCEL_OK";
            } catch (Exception ex) {
                return "CONFLICT:" + ex.getClass().getSimpleName();
            }
        });

        Future<String> approveResult = pool.submit(() -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                leaveService.approve(leaveId, hrAdmin.getId());
                return "APPROVE_OK";
            } catch (Exception ex) {
                return "CONFLICT:" + ex.getClass().getSimpleName();
            }
        });

        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        String r1 = cancelResult.get(10, TimeUnit.SECONDS);
        String r2 = approveResult.get(10, TimeUnit.SECONDS);
        pool.shutdownNow();

        // Exactly one operation must win and the other must fail with conflict
        boolean cancelWon = "CANCEL_OK".equals(r1) && r2.startsWith("CONFLICT:");
        boolean approveWon = "APPROVE_OK".equals(r2) && r1.startsWith("CONFLICT:");
        assertThat(cancelWon ^ approveWon)
            .as("Expected exactly one winner, got cancel=%s, approve=%s", r1, r2)
            .isTrue();

        LeaveRequest finalState = leaveRepo.findById(leaveId).orElseThrow();
        if (cancelWon) {
            assertThat(finalState.getStatus()).isEqualTo(LeaveStatus.CANCELLED);
            assertThat(finalState.getApprovedBy()).isNull();
        } else {
            assertThat(finalState.getStatus()).isEqualTo(LeaveStatus.APPROVED);
            assertThat(finalState.getApprovedBy()).isNotNull();
            assertThat(finalState.getApprovedBy().getId()).isEqualTo(hrAdmin.getId());
        }
    }
}
