package com.hrms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.entity.Attendance;
import com.hrms.entity.Role;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.*;
import com.hrms.service.AttendanceService;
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
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:M2GeofencedAttendanceTest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class M2GeofencedAttendanceTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AttendanceService attendanceService;
    @Autowired private AttendanceRepository attendanceRepo;
    @Autowired private UserRepository userRepo;
    @Autowired private RoleRepository roleRepo;
    @Autowired private WorksiteRepository worksiteRepo;
    @Autowired private LeaveRequestRepository leaveRepo;
    @Autowired private PayrollRepository payrollRepo;
    @Autowired private PerformanceReviewRepository reviewRepo;
    @Autowired private DepartmentRepository deptRepo;
    @Autowired private TelegramAccountLinkRepository tgLinkRepo;
    @Autowired private TelegramLinkTokenRepository tgTokenRepo;
    @Autowired private PasswordEncoder passwordEncoder;

    private Worksite siteA;
    private Worksite siteB;
    private User employee;
    private String empToken;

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

        Role empRole = roleRepo.findByName(Role.RoleName.ROLE_EMPLOYEE).orElseThrow();

        siteA = worksiteRepo.save(Worksite.builder()
            .name("Riverside Campus")
            .latitude(11.556400)
            .longitude(104.928200)
            .geofenceRadiusMeters(100.0)
            .active(true)
            .build());

        siteB = worksiteRepo.save(Worksite.builder()
            .name("Harbor Annex")
            .latitude(11.570000)
            .longitude(104.940000)
            .geofenceRadiusMeters(100.0)
            .active(true)
            .build());

        employee = userRepo.save(User.builder()
            .employeeId("600001")
            .email("dara.site@example.test")
            .password(passwordEncoder.encode("DaraPass#2026!"))
            .firstName("Dara")
            .lastName("Site")
            .worksite(siteA)
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "email", "dara.site@example.test",
                    "password", "DaraPass#2026!"
                ))))
            .andExpect(status().isOk())
            .andReturn();
        empToken = objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    /**
     * Computes a latitude offset north of siteA producing the requested exact distance in metres.
     */
    private double latOffsetForMeters(double meters) {
        return siteA.getLatitude() + Math.toDegrees(meters / 6_371_000.0);
    }

    @Test
    void enforcesUnrounded100mBoundaryPolicyAndLeavesDbUnchangedOnRejection() throws Exception {
        // 100.04m (> 100.0m unrounded even though rounding to 0 decimals would be 100) MUST BE REJECTED
        double latJustOutside = latOffsetForMeters(100.04);
        assertThat(AttendanceService.calculateDistanceMeters(
            latJustOutside, siteA.getLongitude(), siteA.getLatitude(), siteA.getLongitude()))
            .isGreaterThan(100.0);

        mockMvc.perform(post("/api/v1/employee/attendance/clock-in")
                .header("Authorization", "Bearer " + empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "latitude", latJustOutside,
                    "longitude", siteA.getLongitude(),
                    "accuracyMeters", 12.0,
                    "capturedAt", Instant.now().toString()
                ))))
            .andExpect(status().isBadRequest());
        assertThat(attendanceRepo.count()).isZero();

        // Stale reading (> 60s old) rejected, DB unchanged
        mockMvc.perform(post("/api/v1/employee/attendance/clock-in")
                .header("Authorization", "Bearer " + empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "latitude", siteA.getLatitude(),
                    "longitude", siteA.getLongitude(),
                    "accuracyMeters", 10.0,
                    "capturedAt", Instant.now().minusSeconds(95).toString()
                ))))
            .andExpect(status().isBadRequest());
        assertThat(attendanceRepo.count()).isZero();

        // Uncertainty alone exceeds 100 m, DB unchanged
        mockMvc.perform(post("/api/v1/employee/attendance/clock-in")
                .header("Authorization", "Bearer " + empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "latitude", siteA.getLatitude(),
                    "longitude", siteA.getLongitude(),
                    "accuracyMeters", 101.0,
                    "capturedAt", Instant.now().toString()
                ))))
            .andExpect(status().isBadRequest());
        assertThat(attendanceRepo.count()).isZero();

        // Clock-out without check-in rejected (409), DB unchanged
        mockMvc.perform(post("/api/v1/employee/attendance/clock-out")
                .header("Authorization", "Bearer " + empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "latitude", siteA.getLatitude(),
                    "longitude", siteA.getLongitude(),
                    "accuracyMeters", 10.0,
                    "capturedAt", Instant.now().toString()
                ))))
            .andExpect(status().isConflict());
        assertThat(attendanceRepo.count()).isZero();

        // 89.98 m plus 10 m uncertainty is within 100 m
        double latAtBoundary = latOffsetForMeters(89.98);
        assertThat(AttendanceService.calculateDistanceMeters(
            latAtBoundary, siteA.getLongitude(), siteA.getLatitude(), siteA.getLongitude()))
            .isLessThanOrEqualTo(100.0);

        mockMvc.perform(post("/api/v1/employee/attendance/clock-in")
                .header("Authorization", "Bearer " + empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "latitude", latAtBoundary,
                    "longitude", siteA.getLongitude(),
                    "accuracyMeters", 10.0,
                    "capturedAt", Instant.now().toString(),
                    "idempotencyKey", "tap-key-001"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.checkInWorksiteId").value(siteA.getId()))
            .andExpect(jsonPath("$.checkInWorksiteName").value("Riverside Campus"));
        assertThat(attendanceRepo.count()).isEqualTo(1);

        // Duplicate tap with same idempotencyKey returns same persisted row
        mockMvc.perform(post("/api/v1/employee/attendance/clock-in")
                .header("Authorization", "Bearer " + empToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "latitude", latAtBoundary,
                    "longitude", siteA.getLongitude(),
                    "accuracyMeters", 10.0,
                    "capturedAt", Instant.now().toString(),
                    "idempotencyKey", "tap-key-001"
                ))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.checkInWorksiteName").value("Riverside Campus"));
        assertThat(attendanceRepo.count()).isEqualTo(1);
    }

    @Test
    void concurrentCheckInProducesOneEffectiveActionAndPreservesOriginalSiteAfterReassignment() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<String> task = () -> {
            ready.countDown();
            start.await(5, TimeUnit.SECONDS);
            try {
                attendanceService.clockIn(employee.getId(), LocationAttendanceRequest.builder()
                    .latitude(siteA.getLatitude())
                    .longitude(siteA.getLongitude())
                    .accuracyMeters(8.0)
                    .capturedAt(Instant.now())
                    .build(), "WEB");
                return "OK";
            } catch (Exception ex) {
                return "CONFLICT:" + ex.getClass().getSimpleName();
            }
        };

        Future<String> f1 = pool.submit(task);
        Future<String> f2 = pool.submit(task);
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        String r1 = f1.get(10, TimeUnit.SECONDS);
        String r2 = f2.get(10, TimeUnit.SECONDS);
        pool.shutdownNow();

        assertThat(("OK".equals(r1) && r2.startsWith("CONFLICT:"))
            || ("OK".equals(r2) && r1.startsWith("CONFLICT:")))
            .as("Expected exactly one check-in to succeed, got r1=%s, r2=%s", r1, r2)
            .isTrue();
        assertThat(attendanceRepo.count()).isEqualTo(1);

        // Reassign employee from Riverside Campus to Harbor Annex
        employee.setWorksite(siteB);
        userRepo.save(employee);

        // Original check-in site remains identifiable as Riverside Campus
        Attendance stored = attendanceRepo.findAll().get(0);
        assertThat(stored.getCheckInWorksiteId()).isEqualTo(siteA.getId());
        assertThat(stored.getCheckInWorksiteName()).isEqualTo("Riverside Campus");
    }
}
