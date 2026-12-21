package com.hrms;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.config.AppTelegramProperties;
import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.entity.*;
import com.hrms.entity.MissedCheckoutReminder.DeliveryStatus;
import com.hrms.repository.*;
import com.hrms.security.JwtUtil;
import com.hrms.service.*;
import com.hrms.service.TelegramReminderSender.Outcome;
import com.hrms.service.TelegramReminderSender.SendResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.main.allow-bean-definition-overriding=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class F1ToF5AttendanceDeliveryIntegrationTest {

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current = new AtomicReference<>(Instant.parse("2026-12-18T15:00:00Z"));
        void set(Instant instant) { current.set(instant); }
        @Override public ZoneId getZone() { return ZoneId.of("Asia/Phnom_Penh"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return current.get(); }
    }

    static class FakeReminderSender implements TelegramReminderSender {
        final List<String> sentTexts = new CopyOnWriteArrayList<>();
        final List<Long> sentChats = new CopyOnWriteArrayList<>();
        final List<String> sentUrls = new CopyOnWriteArrayList<>();
        final AtomicReference<SendResult> nextResult = new AtomicReference<>(
            new SendResult(Outcome.SENT, 200, 9001L, "OK"));
        final AtomicInteger calls = new AtomicInteger(0);

        void reset(SendResult result) {
            sentTexts.clear();
            sentChats.clear();
            sentUrls.clear();
            calls.set(0);
            nextResult.set(result);
        }

        @Override
        public SendResult sendMissedCheckoutReminder(Long chatId, String text, String statusWebAppUrl) {
            calls.incrementAndGet();
            sentChats.add(chatId);
            sentTexts.add(text);
            sentUrls.add(statusWebAppUrl);
            return nextResult.get();
        }
    }

    @TestConfiguration
    static class TestBeans {
        @Bean @Primary
        MutableClock testClock() { return new MutableClock(); }

        @Bean @Primary
        FakeReminderSender fakeReminderSender() { return new FakeReminderSender(); }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MutableClock clock;
    @Autowired FakeReminderSender fakeSender;
    @Autowired JwtUtil jwtUtil;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AppTelegramProperties telegramProperties;
    @Autowired MissedCheckoutReminderService reminderService;
    @Autowired AttendanceService attendanceService;

    @Autowired RoleRepository roleRepo;
    @Autowired UserRepository userRepo;
    @Autowired WorksiteRepository worksiteRepo;
    @Autowired WorkScheduleRepository scheduleRepo;
    @Autowired AttendanceRepository attendanceRepo;
    @Autowired AttendanceCorrectionRepository correctionRepo;
    @Autowired MissedCheckoutReminderRepository reminderRepo;
    @Autowired TelegramAccountLinkRepository linkRepo;
    @Autowired TelegramLinkTokenRepository tokenRepo;
    @Autowired TelegramSessionRepository sessionRepo;

    private Worksite siteA;
    private Worksite siteB;
    private User superAdmin;
    private User hrSiteA;
    private User hrSiteB;
    private User empA;
    private User empB;
    private String superToken;
    private String hrAToken;
    private String hrBToken;
    private String empAToken;
    private String empBToken;

    @Autowired OvertimeRequestRepository overtimeRequests;
    @Autowired PayrollRepository payrolls;
    @Autowired OutingRepository outings;
    @Autowired ShiftTemplateRepository templates;

    private void recurring() throws Exception {
        var res = mockMvc.perform(post("/api/v1/admin/shift-templates").header("Authorization","Bearer " + hrAToken)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"name":"Office","startTime":"08:00","endTime":"17:00","lunchStart":"12:00","lunchEnd":"13:00",
                 "weekdays":"12345","holidays":"2026-12-21","regularRate":1.5,"weekendRate":2,"holidayRate":3}
                """)).andExpect(status().isOk()).andExpect(jsonPath("$.lateGrace").value(15)).andReturn();
        long templateId = objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
        String body = """
            {"firstName":"Nora","lastName":"Night","employeeId":"900010","email":"empa.f15@example.test",
             "baseSalary":"19200","shiftTemplateId":%d}
            """.formatted(templateId);
        mockMvc.perform(put("/api/v1/admin/users/" + empA.getId()).header("Authorization","Bearer " + hrAToken)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/admin/users/" + empB.getId()).header("Authorization","Bearer " + hrBToken)
            .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
    }

    private Attendance punch(String utc, boolean in) {
        clock.set(Instant.parse("2026-12-" + utc + ":00Z"));
        var fix = fixAt(siteA, clock.instant(), UUID.randomUUID().toString());
        return in ? attendanceService.clockIn(empA.getId(), fix, "WEB") :
            attendanceService.clockOut(empA.getId(), fix, "TELEGRAM");
    }

    @Test
    void splitShiftOutingAndApprovedPayroll() throws Exception {
        recurring();
        assertThat(punch("18T01:00", true).getStatus()).isEqualTo(Attendance.AttendanceStatus.PRESENT);
        assertThat(punch("18T05:00", false).awaitingReturn()).isTrue();
        clock.set(Instant.parse("2026-12-18T06:16:00Z"));
        mockMvc.perform(get("/api/v1/admin/missing-returns").header("Authorization","Bearer " + hrAToken))
            .andExpect(jsonPath("$[0].employeeId").value("900010"));
        mockMvc.perform(get("/api/v1/admin/missing-returns").header("Authorization","Bearer " + hrBToken))
            .andExpect(jsonPath("$").isEmpty());
        punch("18T06:00", true);
        var trip = mockMvc.perform(post("/api/v1/employee/outings").header("Authorization","Bearer " + empAToken)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"workday":"2026-12-18","departure":"14:00","arrival":"15:00","reason":"Appointment"}
                """)).andExpect(status().isOk()).andReturn();
        var tripId = objectMapper.readTree(trip.getResponse().getContentAsString()).get("id").asLong();
        mockMvc.perform(post("/api/v1/admin/outings/" + tripId + "/decision").header("Authorization","Bearer " + hrAToken)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"status":"UNPAID","note":"Approved"}
                """)).andExpect(status().isOk());
        var row = punch("18T11:30", false);
        assertThat(row.getHoursWorked()).isEqualTo(9.5);
        assertThat(attendanceRepo.count()).isOne();
        var ot = overtimeRequests.findAll().get(0);
        assertThat(ot.getMinutes()).isEqualTo(90);
        String payroll = """
            {"employeeId":"900010","fullTimeWorkHours":160,"payPeriodStart":"2026-12-01","payPeriodEnd":"2026-12-31"}
            """;
        mockMvc.perform(post("/api/v1/admin/payroll/calculate").header("Authorization","Bearer " + hrAToken)
            .contentType(MediaType.APPLICATION_JSON).content(payroll)).andExpect(status().isConflict());
        mockMvc.perform(post("/api/v1/admin/overtime/" + ot.getId() + "/decision").header("Authorization","Bearer " + hrAToken)
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"status":"APPROVED","note":"Confirmed","version":0}
                """)).andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/admin/payroll/calculate").header("Authorization","Bearer " + hrAToken)
            .contentType(MediaType.APPLICATION_JSON).content(payroll)).andExpect(status().isOk())
            .andExpect(jsonPath("$.overtimePay").value(22.5)).andExpect(jsonPath("$.extraSalary").value(0))
            .andExpect(jsonPath("$.outingDeduction").value(10));
    }

    @Test
    void missingLunchReturnRequiresIndependentCorrection() throws Exception {
        recurring();
        punch("18T01:00", true);
        var lunch = punch("18T05:00", false);
        clock.set(Instant.parse("2026-12-18T11:00:00Z"));
        mockMvc.perform(get("/api/v1/employee/attendance/missing-returns")
            .header("Authorization","Bearer " + empAToken)).andExpect(jsonPath("$[0].missingReturn").value(true));
        var submitted = mockMvc.perform(post("/api/v1/employee/attendance/corrections")
            .header("Authorization","Bearer " + empAToken).contentType(MediaType.APPLICATION_JSON).content("""
                {"workday":"2026-12-18","start":"08:00","returnTime":"13:00","end":"17:00","reason":"Missed return"}
                """)).andExpect(status().isOk()).andReturn();
        long id = objectMapper.readTree(submitted.getResponse().getContentAsString()).get("id").asLong();
        mockMvc.perform(post("/api/v1/admin/attendance/corrections/" + id + "/review")
            .header("Authorization","Bearer " + hrAToken).contentType(MediaType.APPLICATION_JSON).content("""
                {"action":"forward"}
                """)).andExpect(status().isOk());
        assertThat(attendanceRepo.findById(lunch.getId()).orElseThrow().awaitingReturn()).isTrue();
        mockMvc.perform(post("/api/v1/super-admin/corrections/" + id + "/approve")
                .header("X-Worksite-Id", siteA.getId())
            .header("Authorization","Bearer " + superToken)).andExpect(status().isOk());
        var corrected = attendanceRepo.findById(lunch.getId()).orElseThrow();
        assertThat(corrected.awaitingReturn()).isFalse();
        assertThat(corrected.getHoursWorked()).isEqualTo(8);
        assertThat(overtimeRequests.count()).isZero();
    }

    @Test
    void newStaffCanOverrideTemplateWithoutChangingOtherStaff() throws Exception {
        recurring();
        var template = templates.findAll().get(0);
        String payload = """
            {"employeeId":"900021","firstName":"New","lastName":"Staff","email":"new.staff@example.test",
             "password":"Test-only-schedule-61","shiftTemplateId":%d,"workStartTime":"09:00","workEndTime":"18:00"}
            """.formatted(template.getId());
        mockMvc.perform(post("/api/v1/admin/users").header("Authorization","Bearer " + hrAToken)
            .contentType(MediaType.APPLICATION_JSON).content(payload)).andExpect(status().isOk());
        var newStaff = userRepo.findByEmployeeId("900021").orElseThrow();
        assertThat(newStaff.getWorkEndTime()).isEqualTo(LocalTime.of(18,0));
        assertThat(userRepo.findById(empA.getId()).orElseThrow().getWorkEndTime()).isEqualTo(LocalTime.of(17,0));
        clock.set(Instant.parse("2026-12-18T02:15:00Z"));
        var checkIn = attendanceService.clockIn(newStaff.getId(), fixAt(siteA, clock.instant(), "override"), "WEB");
        assertThat(checkIn.getStatus()).isEqualTo(Attendance.AttendanceStatus.PRESENT);
        assertThat(checkIn.getScheduledEndAt()).isEqualTo(Instant.parse("2026-12-18T11:00:00Z"));
    }

    @Test
    void daysOffAndHolidayRates() throws Exception {
        recurring();
        assertThat(punch("18T01:16", true).getStatus()).isEqualTo(Attendance.AttendanceStatus.LATE);
        punch("18T05:00", false);
        assertThat(punch("19T03:00", true).getStatus()).isEqualTo(Attendance.AttendanceStatus.PRESENT);
        assertThat(punch("19T05:00", false).getOtRate()).isEqualByComparingTo("2");
        punch("21T03:00", true);
        assertThat(punch("21T05:00", false).getOtRate()).isEqualByComparingTo("3");
        assertThat(overtimeRequests.findAll()).allMatch(r -> r.getMinutes() == 120).hasSize(2);
    }

    @org.junit.jupiter.api.AfterEach
    void clearOvertime() {
        overtimeRequests.deleteAll();
        payrolls.deleteAll();
        outings.deleteAll();
        templates.deleteAll();
    }

    @BeforeEach
    void setUp() {
        reminderRepo.deleteAll();
        correctionRepo.deleteAll();
        sessionRepo.deleteAll();
        tokenRepo.deleteAll();
        linkRepo.deleteAll();
        attendanceRepo.deleteAll();
        scheduleRepo.deleteAll();
        userRepo.deleteAll();
        worksiteRepo.deleteAll();

        fakeSender.reset(new SendResult(Outcome.SENT, 200, 9001L, "OK"));
        // 2026-12-18 22:00 Asia/Phnom_Penh (UTC+7) = 2026-12-18T15:00:00Z
        clock.set(Instant.parse("2026-12-18T15:00:00Z"));

        siteA = worksiteRepo.save(Worksite.builder()
            .name("North Plant").latitude(11.5564).longitude(104.9282)
            .geofenceRadiusMeters(100.0).timezone("Asia/Phnom_Penh").active(true).build());
        siteB = worksiteRepo.save(Worksite.builder()
            .name("South Depot").latitude(11.6000).longitude(104.9500)
            .geofenceRadiusMeters(100.0).timezone("Asia/Phnom_Penh").active(true).build());

        superAdmin = createUser("super.f15@example.test", "900001", "Super", "Owner", Role.RoleName.ROLE_SUPER_ADMIN, null);
        hrSiteA = createUser("hra.f15@example.test", "900002", "Hannah", "North", Role.RoleName.ROLE_HR_ADMIN, siteA);
        hrSiteB = createUser("hrb.f15@example.test", "900003", "Henry", "South", Role.RoleName.ROLE_HR_ADMIN, siteB);
        empA = createUser("empa.f15@example.test", "900010", "Nora", "Night", Role.RoleName.ROLE_EMPLOYEE, siteA);
        empB = createUser("empb.f15@example.test", "900011", "Owen", "Other", Role.RoleName.ROLE_EMPLOYEE, siteB);

        superToken = tokenFor(superAdmin);
        hrAToken = tokenFor(hrSiteA);
        hrBToken = tokenFor(hrSiteB);
        empAToken = tokenFor(empA);
        empBToken = tokenFor(empB);
    }

    private User createUser(String email, String empId, String first, String last, Role.RoleName roleName, Worksite site) {
        Role role = roleRepo.findByName(roleName).orElseThrow();
        return userRepo.save(User.builder()
            .email(email).employeeId(empId)
            .password(passwordEncoder.encode("EphemeralTestPass!2026"))
            .firstName(first).lastName(last)
            .active(true).telegramRemindersEnabled(true).telegramRemindersConsentAt(Instant.now())
            .worksite(site).roles(new HashSet<>(Set.of(role))).build());
    }

    private String tokenFor(User u) {
        var authorities = u.getRoles().stream()
            .map(r -> new org.springframework.security.core.authority.SimpleGrantedAuthority(r.getName().name()))
            .toList();
        var ud = new org.springframework.security.core.userdetails.User(u.getEmail(), u.getPassword(), authorities);
        return jwtUtil.generateToken(ud);
    }

    private LocationAttendanceRequest fixAt(Worksite site, Instant at, String key) {
        return LocationAttendanceRequest.builder()
            .latitude(site.getLatitude()).longitude(site.getLongitude())
            .accuracyMeters(5.0).capturedAt(at).idempotencyKey(key).build();
    }

    private String signedInitData(long tgUserId, String username, long authDate) throws Exception {
        String userJson = "{\"id\":" + tgUserId + ",\"first_name\":\"Nora\",\"username\":\"" + username + "\"}";
        Map<String, String> params = new TreeMap<>();
        params.put("auth_date", String.valueOf(authDate));
        params.put("query_id", "Q-" + UUID.randomUUID());
        params.put("user", userJson);

        StringBuilder dcs = new StringBuilder();
        for (var e : params.entrySet()) {
            if (dcs.length() > 0) dcs.append('\n');
            dcs.append(e.getKey()).append('=').append(e.getValue());
        }
        Mac secretMac = Mac.getInstance("HmacSHA256");
        secretMac.init(new SecretKeySpec("WebAppData".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] secretKey = secretMac.doFinal(telegramProperties.getBotToken().getBytes(StandardCharsets.UTF_8));
        Mac dataMac = Mac.getInstance("HmacSHA256");
        dataMac.init(new SecretKeySpec(secretKey, "HmacSHA256"));
        byte[] digest = dataMac.doFinal(dcs.toString().getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));

        StringBuilder qs = new StringBuilder();
        for (var e : params.entrySet()) {
            if (qs.length() > 0) qs.append('&');
            qs.append(e.getKey()).append('=').append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
        }
        qs.append("&hash=").append(hex);
        return qs.toString();
    }

    @Test
    void f1AndF4_receiptEmptyConfirmedRejectedMidnightRecoveryOvernightShiftAndConcurrency() throws Exception {
        // 1. First-time user gets clear NO_HISTORY empty state
        mockMvc.perform(get("/api/v1/employee/attendance/status")
                .header("Authorization", "Bearer " + empAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("NO_HISTORY"))
            .andExpect(jsonPath("$.latestAction").value("NONE"))
            .andExpect(jsonPath("$.openShift").value(false));

        // 2. Schedule validation: end <= start rejected
        mockMvc.perform(post("/api/v1/admin/schedules")
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"900010\",\"startDate\":\"2026-12-18\",\"startTime\":\"22:00\",\"endDate\":\"2026-12-18\",\"endTime\":\"21:00\",\"graceMinutes\":30}"))
            .andExpect(status().isBadRequest());

        // 3. Valid overnight shift: 2026-12-18 22:00 -> 2026-12-19 06:00 (Asia/Phnom_Penh), grace 30 min
        MvcResult schedRes = mockMvc.perform(post("/api/v1/admin/schedules")
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"900010\",\"startDate\":\"2026-12-18\",\"startTime\":\"22:00\",\"endDate\":\"2026-12-19\",\"endTime\":\"06:00\",\"graceMinutes\":30}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.overnight").value(true))
            .andReturn();
        Long scheduleId = objectMapper.readTree(schedRes.getResponse().getContentAsString()).get("id").asLong();

        // Overlapping schedule rejected
        mockMvc.perform(post("/api/v1/admin/schedules")
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"900010\",\"startDate\":\"2026-12-19\",\"startTime\":\"05:00\",\"endDate\":\"2026-12-19\",\"endTime\":\"13:00\",\"graceMinutes\":30}"))
            .andExpect(status().isConflict());

        // 4. Rejected punch (outside 100m) leaves attendance unchanged
        LocationAttendanceRequest farFix = LocationAttendanceRequest.builder()
            .latitude(11.5600).longitude(104.9282).accuracyMeters(10.0)
            .capturedAt(clock.instant()).build();
        mockMvc.perform(post("/api/v1/employee/attendance/clock-in")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(farFix)))
            .andExpect(status().isBadRequest());
        assertThat(attendanceRepo.count()).isZero();

        // 5. Simultaneous Web + Telegram clock-in at 22:00 produces exactly ONE shift
        Instant checkInInstant = Instant.parse("2026-12-18T15:00:00Z"); // 22:00 local
        clock.set(checkInInstant);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch startGate = new CountDownLatch(1);
        Future<Boolean> webFuture = pool.submit(() -> {
            startGate.await();
            try {
                attendanceService.clockIn(empA.getId(), fixAt(siteA, checkInInstant, "web-race-1"), "WEB");
                return true;
            } catch (Exception e) { return false; }
        });
        Future<Boolean> tgFuture = pool.submit(() -> {
            startGate.await();
            try {
                attendanceService.clockIn(empA.getId(), fixAt(siteA, checkInInstant, "tg-race-1"), "TELEGRAM");
                return true;
            } catch (Exception e) { return false; }
        });
        startGate.countDown();
        boolean r1 = webFuture.get(10, TimeUnit.SECONDS);
        boolean r2 = tgFuture.get(10, TimeUnit.SECONDS);
        pool.shutdownNow();
        assertThat(r1 ^ r2).isTrue();
        assertThat(attendanceRepo.count()).isEqualTo(1);

        // Post-check-in edit rule: changing start time after check-in is blocked (409)
        mockMvc.perform(put("/api/v1/admin/schedules/" + scheduleId)
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"900010\",\"startDate\":\"2026-12-18\",\"startTime\":\"21:00\",\"endDate\":\"2026-12-19\",\"endTime\":\"06:00\",\"graceMinutes\":30}"))
            .andExpect(status().isConflict());

        // 6. Reopen after midnight (00:15 local = 2026-12-18T17:15:00Z): Web & Telegram Mini App status show open shift
        clock.set(Instant.parse("2026-12-18T17:15:00Z"));
        mockMvc.perform(get("/api/v1/employee/attendance/status")
                .header("Authorization", "Bearer " + empAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("CHECKED_IN"))
            .andExpect(jsonPath("$.workday").value("2026-12-18"))
            .andExpect(jsonPath("$.worksite").value("North Plant"))
            .andExpect(jsonPath("$.openShift").value(true))
            .andExpect(jsonPath("$.overdue").value(false));

        // Link Telegram & verify Mini App session + read-only /mini-app/status recovery
        linkRepo.save(TelegramAccountLink.builder()
            .user(empA).telegramUserId(77001122L).telegramUsername("nora_tg")
            .linkedAt(Instant.now().minusSeconds(60)).active(true).build());
        String initData = signedInitData(77001122L, "nora_tg", Instant.now().getEpochSecond());
        MvcResult sessionRes = mockMvc.perform(post("/api/v1/telegram/mini-app/session")
                .header("X-Telegram-Init-Data", initData))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.linked").value(true))
            .andExpect(jsonPath("$.receipt.state").value("CHECKED_IN"))
            .andExpect(jsonPath("$.receipt.workday").value("2026-12-18"))
            .andExpect(jsonPath("$.receipt.worksite").value("North Plant"))
            .andReturn();
        String statusToken = objectMapper.readTree(sessionRes.getResponse().getContentAsString()).get("statusToken").asText();

        // Compare shift count before and after read-only status checks (must remain 1)
        long countBeforeRead = attendanceRepo.count();
        mockMvc.perform(get("/api/v1/telegram/mini-app/status")
                .header("X-Telegram-Status-Token", statusToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("CHECKED_IN"))
            .andExpect(jsonPath("$.openShift").value(true));
        assertThat(attendanceRepo.count()).isEqualTo(countBeforeRead);

        // Interrupted session recovery: invalid token -> 401; reopening with fresh signed initData recovers saved receipt
        mockMvc.perform(get("/api/v1/telegram/mini-app/status")
                .header("X-Telegram-Status-Token", "expired-or-interrupted-token"))
            .andExpect(status().isUnauthorized());
        String freshInitData = signedInitData(77001122L, "nora_tg", Instant.now().getEpochSecond());
        mockMvc.perform(post("/api/v1/telegram/mini-app/session")
                .header("X-Telegram-Init-Data", freshInitData))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.receipt.state").value("CHECKED_IN"))
            .andExpect(jsonPath("$.receipt.worksite").value("North Plant"));
        assertThat(attendanceRepo.count()).isEqualTo(countBeforeRead);

        // 7. Cutoff boundaries: scheduledEndAt = 2026-12-18T23:00:00Z (06:00 local), grace = 30m -> cutoff = 23:30:00Z
        // 1s before cutoff -> NOT overdue
        clock.set(Instant.parse("2026-12-18T23:29:59Z"));
        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .header("Authorization", "Bearer " + hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.overdueOpenShifts").value(0));

        // Exactly at cutoff -> NOT overdue
        clock.set(Instant.parse("2026-12-18T23:30:00Z"));
        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .header("Authorization", "Bearer " + hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.overdueOpenShifts").value(0));

        // 1s after cutoff -> IS overdue!
        clock.set(Instant.parse("2026-12-18T23:30:01Z"));
        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .header("Authorization", "Bearer " + hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.overdueOpenShifts").value(1))
            .andExpect(jsonPath("$.items[0].type").value("OVERDUE_OPEN_SHIFT"));

        // 8. Checkout at 06:00 next day closes the SAME overnight shift (8.0h) and clears overdue exception
        Instant checkOutInstant = Instant.parse("2026-12-18T23:00:00Z"); // 06:00 local Dec 19
        clock.set(checkOutInstant);
        mockMvc.perform(post("/api/v1/employee/attendance/clock-out")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(fixAt(siteA, checkOutInstant, "web-out-1"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.date").value("2026-12-18"))
            .andExpect(jsonPath("$.hoursWorked").value(8.0));
        assertThat(attendanceRepo.count()).isEqualTo(1);

        // Overdue list is now empty even past cutoff
        clock.set(Instant.parse("2026-12-18T23:45:00Z"));
        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .header("Authorization", "Bearer " + hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.overdueOpenShifts").value(0));

        // Reassign employee to Site B: historical receipt STILL shows North Plant!
        empA.setWorksite(siteB);
        userRepo.save(empA);
        mockMvc.perform(get("/api/v1/employee/attendance/status")
                .header("Authorization", "Bearer " + empAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.state").value("CHECKED_OUT"))
            .andExpect(jsonPath("$.worksite").value("North Plant"));
    }

    @Test
    void f2AndF3_employeeCorrectionsMissingRowIdempotencyRejectionConcurrentApprovalAndSiteIsolation() throws Exception {
        // Set clock to 2026-12-19 10:00 local (03:00Z)
        clock.set(Instant.parse("2026-12-19T03:00:00Z"));

        // Unscheduled employee checks in -> never appears on overdue exception list
        Attendance unscheduled = attendanceService.clockIn(empB.getId(), fixAt(siteB, clock.instant(), "unsched-1"), "WEB");
        clock.set(Instant.parse("2026-12-20T03:00:00Z"));
        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .header("Authorization", "Bearer " + hrBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.overdueOpenShifts").value(0));

        // Employee A cannot submit a correction targeting Employee B's attendance row (403)
        mockMvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"attendanceId\":" + unscheduled.getId() + ",\"start\":\"09:00\",\"end\":\"17:00\",\"reason\":\"Not mine\"}"))
            .andExpect(status().isForbidden());

        // Employee A submits a missing-row correction for workday 2026-12-17 with idempotencyKey
        String payload = "{\"workday\":\"2026-12-17\",\"start\":\"08:30\",\"endDate\":\"2026-12-17\",\"end\":\"17:30\",\"reason\":\"Phone battery died\",\"idempotencyKey\":\"idem-miss-1\"}";
        MvcResult firstSub = mockMvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUBMITTED_TO_HR"))
            .andExpect(jsonPath("$.stageLabel").value("Submitted to site HR"))
            .andReturn();
        Long corrId = objectMapper.readTree(firstSub.getResponse().getContentAsString()).get("id").asLong();

        // Retry with same idempotencyKey resolves to the EXACT SAME single request
        mockMvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(corrId));
        assertThat(correctionRepo.count()).isEqualTo(1);
        // Attendance remains unchanged while pending
        assertThat(attendanceRepo.findByUserIdAndDate(empA.getId(), LocalDate.of(2026, 12, 17))).isEmpty();

        // F2 Site isolation + worksite-local daily filter (?date=YYYY-MM-DD):
        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .param("date", "2026-12-17")
                .header("Authorization", "Bearer " + hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.total").value(1))
            .andExpect(jsonPath("$.counts.pendingHrCorrections").value(1))
            .andExpect(jsonPath("$.items.length()").value(1));

        // Different workday filter returns 0 matching counts and 0 rows
        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .param("date", "2026-12-18")
                .header("Authorization", "Bearer " + hrAToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.total").value(0))
            .andExpect(jsonPath("$.items.length()").value(0));

        // Mini App F3 flow: linked employee opens history and submits an incorrect-punch correction with idempotency retry
        linkRepo.save(TelegramAccountLink.builder()
            .user(empA).telegramUserId(77112233L).telegramUsername("nora_f3")
            .linkedAt(Instant.now().minusSeconds(60)).active(true).build());
        String f3Init = signedInitData(77112233L, "nora_f3", Instant.now().getEpochSecond());
        MvcResult f3Sess = mockMvc.perform(post("/api/v1/telegram/mini-app/session")
                .header("X-Telegram-Init-Data", f3Init))
            .andExpect(status().isOk()).andReturn();
        String f3StatusToken = objectMapper.readTree(f3Sess.getResponse().getContentAsString()).get("statusToken").asText();

        mockMvc.perform(get("/api/v1/telegram/mini-app/history")
                .header("X-Telegram-Status-Token", f3StatusToken))
            .andExpect(status().isOk());

        String miniMissingPayload = "{\"workday\":\"2026-12-15\",\"start\":\"08:00\",\"endDate\":\"2026-12-15\",\"end\":\"17:00\",\"reason\":\"Mini App missing punch\",\"idempotencyKey\":\"tg-idem-1\"}";
        MvcResult miniSub1 = mockMvc.perform(post("/api/v1/telegram/mini-app/corrections")
                .header("X-Telegram-Status-Token", f3StatusToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(miniMissingPayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SUBMITTED_TO_HR"))
            .andReturn();
        Long miniCorrId = objectMapper.readTree(miniSub1.getResponse().getContentAsString()).get("id").asLong();

        // Retry after lost response resolves to the same single request
        mockMvc.perform(post("/api/v1/telegram/mini-app/corrections")
                .header("X-Telegram-Status-Token", f3StatusToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content(miniMissingPayload))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(miniCorrId));

        mockMvc.perform(get("/api/v1/telegram/mini-app/corrections")
                .header("X-Telegram-Status-Token", f3StatusToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/v1/admin/attendance/exceptions")
                .header("Authorization", "Bearer " + hrBToken))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.total").value(0));

        mockMvc.perform(get("/api/v1/admin/attendance/exceptions/CORRECTION/" + corrId)
                .header("Authorization", "Bearer " + hrBToken))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/admin/attendance/corrections/" + corrId + "/review")
                .header("Authorization", "Bearer " + hrBToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"forward\",\"note\":\"cross-site attempt\"}"))
            .andExpect(status().isForbidden());

        // Site A HR forwards to Super Admin -> stage becomes PENDING; attendance STILL unchanged
        mockMvc.perform(post("/api/v1/admin/attendance/corrections/" + corrId + "/review")
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"forward\",\"note\":\"Verified with supervisor\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.stageLabel").value("Pending Super Admin approval"));
        assertThat(attendanceRepo.findByUserIdAndDate(empA.getId(), LocalDate.of(2026, 12, 17))).isEmpty();

        // Concurrent Super Admin approvals: exactly ONE succeeds, second gets 409, attendance created ONCE
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        Callable<Integer> approveCall = () -> {
            gate.await();
            return mockMvc.perform(post("/api/v1/super-admin/corrections/" + corrId + "/approve")
                .header("X-Worksite-Id", siteA.getId())
                    .header("Authorization", "Bearer " + superToken)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"note\":\"Approved missing punch\"}"))
                .andReturn().getResponse().getStatus();
        };
        Future<Integer> a1 = pool.submit(approveCall);
        Future<Integer> a2 = pool.submit(approveCall);
        gate.countDown();
        List<Integer> statuses = List.of(a1.get(10, TimeUnit.SECONDS), a2.get(10, TimeUnit.SECONDS));
        pool.shutdownNow();
        assertThat(statuses).containsExactlyInAnyOrder(200, 409);

        Attendance created = attendanceRepo.findByUserIdAndDate(empA.getId(), LocalDate.of(2026, 12, 17)).orElseThrow();
        assertThat(created.getHoursWorked()).isEqualTo(9.0);
        assertThat(created.getCheckInWorksiteId()).isEqualTo(siteA.getId());

        // Second submission rejected by Site HR -> attendance stays unchanged and decision note visible
        MvcResult rejSub = mockMvc.perform(post("/api/v1/employee/attendance/corrections")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workday\":\"2026-12-16\",\"start\":\"09:00\",\"endDate\":\"2026-12-16\",\"end\":\"18:00\",\"reason\":\"Forgot punch\",\"idempotencyKey\":\"idem-rej-1\"}"))
            .andExpect(status().isOk())
            .andReturn();
        Long rejId = objectMapper.readTree(rejSub.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/v1/admin/attendance/corrections/" + rejId + "/review")
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"action\":\"reject\",\"note\":\"On approved leave that day\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.decisionNote").value("On approved leave that day"));
        assertThat(attendanceRepo.findByUserIdAndDate(empA.getId(), LocalDate.of(2026, 12, 16))).isEmpty();
    }

    @Test
    void f5_remindersSuppressionConcurrentWorkersRestartAndAmbiguousDelivery() throws Exception {
        // Create scheduled shift for empA: 2026-12-18 22:00 -> 2026-12-19 06:00, grace 30 min
        clock.set(Instant.parse("2026-12-18T15:00:00Z"));
        mockMvc.perform(post("/api/v1/admin/schedules")
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"900010\",\"startDate\":\"2026-12-18\",\"startTime\":\"22:00\",\"endDate\":\"2026-12-19\",\"endTime\":\"06:00\",\"graceMinutes\":30}"))
            .andExpect(status().isOk());

        Attendance shift = attendanceService.clockIn(empA.getId(), fixAt(siteA, clock.instant(), "f5-in-1"), "WEB");
        linkRepo.save(TelegramAccountLink.builder()
            .user(empA).telegramUserId(88009911L).telegramUsername("nora_tg")
            .linkedAt(Instant.now().minusSeconds(60)).active(true).build());

        // Move past cutoff (23:30:01Z)
        clock.set(Instant.parse("2026-12-18T23:31:00Z"));

        // 1. Concurrent workers racing -> exactly 1 reminder delivered, no coordinates/secrets in text
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        Future<MissedCheckoutReminderService.RunSummary> w1 = pool.submit(() -> {
            gate.await();
            return reminderService.processDueReminders("worker-1");
        });
        Future<MissedCheckoutReminderService.RunSummary> w2 = pool.submit(() -> {
            gate.await();
            return reminderService.processDueReminders("worker-2");
        });
        gate.countDown();
        var s1 = w1.get(10, TimeUnit.SECONDS);
        var s2 = w2.get(10, TimeUnit.SECONDS);
        pool.shutdownNow();
        assertThat(s1.sent() + s2.sent()).isEqualTo(1);
        assertThat(fakeSender.calls.get()).isEqualTo(1);
        assertThat(fakeSender.sentTexts.get(0)).contains("North Plant", "2026-12-18", "/status");
        assertThat(fakeSender.sentTexts.get(0)).doesNotContain("11.5564", "104.9282", telegramProperties.getBotToken());

        // 2. Simulated service restart / repeated scheduler run -> 0 duplicate sends!
        var restartRun = reminderService.processDueReminders("worker-after-restart");
        assertThat(restartRun.sent()).isZero();
        assertThat(fakeSender.calls.get()).isEqualTo(1);

        // 3. Ambiguous delivery response (DELIVERY_UNKNOWN): never auto-resent!
        reminderRepo.deleteAll();
        fakeSender.reset(new SendResult(Outcome.DELIVERY_UNKNOWN, null, null, "HttpTimeoutException"));
        var ambigRun = reminderService.processDueReminders("worker-ambig");
        assertThat(ambigRun.deliveryUnknown()).isEqualTo(1);
        MissedCheckoutReminder ambigRow = reminderRepo.findByAttendanceId(shift.getId()).orElseThrow();
        assertThat(ambigRow.getStatus()).isEqualTo(DeliveryStatus.DELIVERY_UNKNOWN);
        assertThat(ambigRow.getNextRetryAt()).isNull();
        // Advance clock and rerun -> MUST NOT auto-resend!
        clock.set(Instant.parse("2026-12-19T01:00:00Z"));
        var afterAmbig = reminderService.processDueReminders("worker-ambig-2");
        assertThat(afterAmbig.sent()).isZero();
        assertThat(fakeSender.calls.get()).isEqualTo(1);

        // 4. Confirmed transient failure (HTTP 503): retries once after backoff
        reminderRepo.deleteAll();
        fakeSender.reset(new SendResult(Outcome.CONFIRMED_FAILURE, 503, null, "HTTP_503"));
        var failRun = reminderService.processDueReminders("worker-fail-1");
        assertThat(failRun.failed()).isEqualTo(1);
        MissedCheckoutReminder failRow = reminderRepo.findByAttendanceId(shift.getId()).orElseThrow();
        assertThat(failRow.getStatus()).isEqualTo(DeliveryStatus.FAILED);
        assertThat(failRow.getNextRetryAt()).isNotNull();

        // Advance past backoff (300s) and succeed
        clock.set(clock.instant().plusSeconds(301));
        fakeSender.nextResult.set(new SendResult(Outcome.SENT, 200, 9002L, "OK"));
        var retryRun = reminderService.processDueReminders("worker-fail-2");
        assertThat(retryRun.sent()).isEqualTo(1);
        assertThat(fakeSender.calls.get()).isEqualTo(2);

        // 5. Consent & suppression checks: unset (null), opted-out (false), unlinked, deactivated, checkout
        reminderRepo.deleteAll();
        fakeSender.reset(new SendResult(Outcome.SENT, 200, 9003L, "OK"));
        empA.setTelegramRemindersEnabled(null);
        userRepo.save(empA);
        var unsetRun = reminderService.processDueReminders("worker-unset");
        assertThat(unsetRun.suppressed()).isEqualTo(1);
        assertThat(fakeSender.calls.get()).isZero();
        assertThat(reminderRepo.findByAttendanceId(shift.getId()).orElseThrow().getLastOutcomeCode())
            .isEqualTo("SUPPRESSED_PREFERENCE_UNSET");

        reminderRepo.deleteAll();
        empA.setTelegramRemindersEnabled(false);
        userRepo.save(empA);
        var optOutRun = reminderService.processDueReminders("worker-optout");
        assertThat(optOutRun.suppressed()).isEqualTo(1);
        assertThat(fakeSender.calls.get()).isZero();
        assertThat(reminderRepo.findByAttendanceId(shift.getId()).orElseThrow().getLastOutcomeCode())
            .isEqualTo("SUPPRESSED_PREFERENCE_DISABLED");

        empA.setTelegramRemindersEnabled(true);
        empA.setTelegramRemindersConsentAt(Instant.now());
        userRepo.save(empA);
        reminderRepo.deleteAll();
        linkRepo.deleteAll();
        var unlinkedRun = reminderService.processDueReminders("worker-unlink");
        assertThat(unlinkedRun.suppressed()).isEqualTo(1);
        assertThat(fakeSender.calls.get()).isZero();
        assertThat(reminderRepo.findByAttendanceId(shift.getId()).orElseThrow().getLastOutcomeCode())
            .isEqualTo("SUPPRESSED_UNLINKED");

        // Re-link, disable employee -> suppressed
        reminderRepo.deleteAll();
        linkRepo.save(TelegramAccountLink.builder()
            .user(empA).telegramUserId(88009911L).telegramUsername("nora_tg")
            .linkedAt(Instant.now().minusSeconds(60)).active(true).build());
        empA.setActive(false);
        userRepo.save(empA);
        var inactiveRun = reminderService.processDueReminders("worker-inactive");
        assertThat(inactiveRun.suppressed()).isEqualTo(1);
        assertThat(fakeSender.calls.get()).isZero();
        assertThat(reminderRepo.findByAttendanceId(shift.getId()).orElseThrow().getLastOutcomeCode())
            .isEqualTo("SUPPRESSED_USER_INACTIVE");

        // Re-activate employee, then complete checkout -> reminder suppressed (no longer open)
        empA.setActive(true);
        userRepo.save(empA);
        reminderRepo.deleteAll();
        attendanceService.clockOut(empA.getId(), fixAt(siteA, clock.instant(), "f5-out-suppress"), "WEB");
        var checkedOutRun = reminderService.processDueReminders("worker-checkedout");
        assertThat(checkedOutRun.sent()).isZero();
        assertThat(fakeSender.calls.get()).isZero();
    }

    @Test
    void f5_inheritedConsentRegression_unlinkRelinkAndPreLinkOptInNeverSendWithoutFreshConsent() throws Exception {
        // Schedule an overdue open shift for empA
        clock.set(Instant.parse("2026-12-18T15:00:00Z"));
        mockMvc.perform(post("/api/v1/admin/schedules")
                .header("Authorization", "Bearer " + hrAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"employeeId\":\"900010\",\"startDate\":\"2026-12-18\",\"startTime\":\"22:00\",\"endDate\":\"2026-12-19\",\"endTime\":\"06:00\",\"graceMinutes\":30}"))
            .andExpect(status().isOk());
        Attendance shift = attendanceService.clockIn(empA.getId(), fixAt(siteA, clock.instant(), "inherit-in-1"), "WEB");
        clock.set(Instant.parse("2026-12-18T23:31:00Z"));

        // 1. Pre-upgrade inherited TRUE (consentAt == null) MUST NOT authorize delivery
        empA.setTelegramRemindersEnabled(true);
        empA.setTelegramRemindersConsentAt(null);
        userRepo.save(empA);
        linkRepo.save(TelegramAccountLink.builder()
            .user(empA).telegramUserId(660000L).telegramUsername("legacy_phone")
            .linkedAt(Instant.now().minusSeconds(60)).active(true).build());
        fakeSender.reset(new SendResult(Outcome.SENT, 200, 9099L, "OK"));
        var inheritedRun = reminderService.processDueReminders("worker-inherited-true");
        assertThat(inheritedRun.suppressed()).isEqualTo(1);
        assertThat(inheritedRun.sent()).isZero();
        assertThat(fakeSender.calls.get()).isZero();
        assertThat(reminderRepo.findByAttendanceId(shift.getId()).orElseThrow().getLastOutcomeCode())
            .isEqualTo("SUPPRESSED_PREFERENCE_UNSET");
        linkRepo.deleteAll();
        reminderRepo.deleteAll();

        // 2. Unlinked employee cannot pre-opt-in before linking Telegram (409)
        empA.setTelegramRemindersEnabled(null);
        empA.setTelegramRemindersConsentAt(null);
        userRepo.save(empA);
        mockMvc.perform(put("/api/v1/employee/telegram/preferences")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"remindersEnabled\":true}"))
            .andExpect(status().isConflict());

        // 2. Link Telegram #1 via /start token, explicitly opt in, then unlink -> consent MUST be cleared (null)
        MvcResult tok1 = mockMvc.perform(post("/api/v1/employee/telegram/link-token")
                .header("Authorization", "Bearer " + empAToken))
            .andExpect(status().isOk()).andReturn();
        String rawToken1 = objectMapper.readTree(tok1.getResponse().getContentAsString()).get("token").asText();
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", telegramProperties.getWebhookSecret())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":{\"message_id\":10,\"date\":1797600000,\"chat\":{\"id\":660001,\"type\":\"private\"},\"from\":{\"id\":660001,\"is_bot\":false,\"username\":\"old_phone\"},\"text\":\"/start " + rawToken1 + "\"}}"))
            .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/employee/telegram/preferences")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"remindersEnabled\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.remindersEnabled").value(true));

        // Unlink Telegram #1 (same path used by /logout and Super Admin revoke-telegram)
        mockMvc.perform(delete("/api/v1/employee/telegram/link")
                .header("Authorization", "Bearer " + empAToken))
            .andExpect(status().isOk());
        assertThat(userRepo.findById(empA.getId()).orElseThrow().getTelegramRemindersEnabled()).isNull();

        // 3. Re-link replacement Telegram #2 -> MUST NOT inherit prior opt-in consent!
        MvcResult tok2 = mockMvc.perform(post("/api/v1/employee/telegram/link-token")
                .header("Authorization", "Bearer " + empAToken))
            .andExpect(status().isOk()).andReturn();
        String rawToken2 = objectMapper.readTree(tok2.getResponse().getContentAsString()).get("token").asText();
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", telegramProperties.getWebhookSecret())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":{\"message_id\":11,\"date\":1797600100,\"chat\":{\"id\":660002,\"type\":\"private\"},\"from\":{\"id\":660002,\"is_bot\":false,\"username\":\"new_phone\"},\"text\":\"/start " + rawToken2 + "\"}}"))
            .andExpect(status().isOk());

        fakeSender.reset(new SendResult(Outcome.SENT, 200, 9100L, "OK"));
        var afterRelink = reminderService.processDueReminders("worker-relink-check");
        assertThat(afterRelink.suppressed()).isEqualTo(1);
        assertThat(afterRelink.sent()).isZero();
        assertThat(fakeSender.calls.get()).isZero();
        assertThat(reminderRepo.findByAttendanceId(shift.getId()).orElseThrow().getLastOutcomeCode())
            .isEqualTo("SUPPRESSED_PREFERENCE_UNSET");

        // 4. After fresh explicit opt-in on Telegram #2 -> reminder delivers to new chat ID 660002
        reminderRepo.deleteAll();
        mockMvc.perform(put("/api/v1/employee/telegram/preferences")
                .header("Authorization", "Bearer " + empAToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"remindersEnabled\":true}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.remindersEnabled").value(true));

        var afterFreshOptIn = reminderService.processDueReminders("worker-fresh-optin");
        assertThat(afterFreshOptIn.sent()).isEqualTo(1);
        assertThat(fakeSender.sentChats).containsExactly(660002L);
    }
}
