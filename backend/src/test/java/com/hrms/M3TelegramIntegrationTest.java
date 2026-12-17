package com.hrms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.config.AppTelegramProperties;
import com.hrms.entity.Role;
import com.hrms.entity.TelegramLinkToken;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.*;
import com.hrms.service.TelegramService;
import com.hrms.service.TelegramBotApiClient;
import com.hrms.service.TelegramChatService.Keyboard;
import com.hrms.service.TelegramChatService.Reply;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.mock.mockito.MockBean;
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

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "spring.datasource.url=jdbc:h2:mem:M3TelegramIntegrationTest;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class M3TelegramIntegrationTest {

    private static final String TEST_BOT_TOKEN = "999999999:TEST_EPHEMERAL_BOT_TOKEN_NOT_REAL";
    private static final String TEST_WEBHOOK_SECRET = "test-ephemeral-webhook-secret-001";

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AppTelegramProperties telegramProperties;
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
    @MockBean private TelegramBotApiClient bot;

    private Worksite site;
    private User lina;
    private User nora;
    private String linaJwt;
    private String noraJwt;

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
        site = worksiteRepo.save(Worksite.builder()
            .name("Riverside Campus")
            .latitude(11.556400)
            .longitude(104.928200)
            .geofenceRadiusMeters(100.0)
            .active(true)
            .build());

        lina = userRepo.save(User.builder()
            .employeeId("700001")
            .email("lina.tg@example.test")
            .password(passwordEncoder.encode("LinaPass#2026!"))
            .firstName("Lina")
            .lastName("Telegram")
            .worksite(site)
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        nora = userRepo.save(User.builder()
            .employeeId("700002")
            .email("nora.tg@example.test")
            .password(passwordEncoder.encode("NoraPass#2026!"))
            .firstName("Nora")
            .lastName("Second")
            .worksite(site)
            .active(true)
            .roles(new HashSet<>(Set.of(empRole)))
            .build());

        linaJwt = login("lina.tg@example.test", "LinaPass#2026!");
        noraJwt = login("nora.tg@example.test", "NoraPass#2026!");
    }

    private Reply chat(int id, Map<String, ?> content) throws Exception {
        clearInvocations(bot);
        var message = new HashMap<String, Object>(Map.of(
            "message_id", id, "date", Instant.now().getEpochSecond(),
            "chat", Map.of("type", "private", "id", 777001L), "from", Map.of("id", 777001L)));
        message.putAll(content);
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", TEST_WEBHOOK_SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("message", message))))
            .andExpect(status().isOk());
        ArgumentCaptor<Reply> reply = ArgumentCaptor.forClass(Reply.class);
        verify(bot, atMostOnce()).sendPrivateReply(eq(777001L), reply.capture());
        return reply.getAllValues().isEmpty() ? null : reply.getValue();
    }

    private void linkChat() throws Exception {
        var response = mockMvc.perform(post("/api/v1/employee/telegram/link-token")
            .header("Authorization", "Bearer " + linaJwt)).andExpect(status().isOk()).andReturn();
        String token = objectMapper.readTree(response.getResponse().getContentAsString()).get("token").asText();
        assertThat(chat(2, Map.of("text", "/start " + token)).keyboard()).isEqualTo(Keyboard.MENU);
    }

    private org.springframework.test.web.servlet.ResultActions miniLogin(String proof, String username, String password)
            throws Exception {
        return mockMvc.perform(post("/api/v1/telegram/mini-app/login")
            .header("X-Telegram-Init-Data", proof).contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(Map.of("username", username, "password", password))));
    }

    @Test
    void passwordLoginConnectsOnlyVerifiedEmployeeAndLogoutRevokesSession() throws Exception {
        String proof = buildSignedInitData(780001L, "lina_tg", Instant.now().getEpochSecond(), TEST_BOT_TOKEN);
        mockMvc.perform(post("/api/v1/telegram/mini-app/session").header("X-Telegram-Init-Data", proof))
            .andExpect(status().isOk()).andExpect(jsonPath("$.loginRequired").value(true))
            .andExpect(jsonPath("$.account").value("@lina_tg")).andExpect(jsonPath("$.session").doesNotExist());
        miniLogin(proof, lina.getEmail(), "wrong-password").andExpect(status().isUnauthorized());
        assertThat(tgLinkRepo.count()).isZero();
        var result = miniLogin(proof, lina.getEmployeeId(), "LinaPass#2026!")
            .andExpect(status().isOk()).andExpect(jsonPath("$.token").doesNotExist())
            .andExpect(jsonPath("$.session").isString()).andReturn();
        verify(bot).sendPrivateReply(eq(780001L), argThat(r -> r.keyboard() == Keyboard.MENU));
        var session = objectMapper.readTree(result.getResponse().getContentAsString()).get("session").asText();
        mockMvc.perform(get("/api/v1/telegram/mini-app/status").header("X-Telegram-Session", session))
            .andExpect(status().isOk()).andExpect(jsonPath("$.employee.firstName").value("Lina"));
        String other = buildSignedInitData(780002L, "other", Instant.now().getEpochSecond(), TEST_BOT_TOKEN);
        miniLogin(other, lina.getEmail(), "LinaPass#2026!").andExpect(status().isConflict());
        assertThat(tgLinkRepo.findByUserId(lina.getId()).orElseThrow().getTelegramUserId()).isEqualTo(780001L);
        mockMvc.perform(post("/api/v1/telegram/webhook")
            .header("X-Telegram-Bot-Api-Secret-Token", TEST_WEBHOOK_SECRET)
            .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(Map.of("message", Map.of(
                "chat", Map.of("id", 780001L, "type", "private"), "from", Map.of("id", 780001L),
                "message_id", 10, "date", Instant.now().getEpochSecond(), "text", "/logout")))))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/telegram/mini-app/status").header("X-Telegram-Session", session))
            .andExpect(status().isForbidden());
        miniLogin(proof, lina.getEmail(), "LinaPass#2026!").andExpect(status().isUnauthorized());
        miniLogin(other, lina.getEmail(), "LinaPass#2026!").andExpect(status().isOk());
    }

    @Test
    void passwordLoginRejectsBadProofAndInactiveEmployee() throws Exception {
        long now = Instant.now().getEpochSecond();
        miniLogin(buildSignedInitData(780003L, "tg", now, "wrong"), lina.getEmail(), "LinaPass#2026!")
            .andExpect(status().isUnauthorized());
        miniLogin(buildSignedInitData(780003L, "tg", now - 900, TEST_BOT_TOKEN), lina.getEmail(), "LinaPass#2026!")
            .andExpect(status().isUnauthorized());
        lina.setActive(false);
        userRepo.save(lina);
        String proof = buildSignedInitData(780003L, "tg", now, TEST_BOT_TOKEN);
        miniLogin(proof, lina.getEmail(), "LinaPass#2026!").andExpect(status().isUnauthorized());
        assertThat(tgLinkRepo.count()).isZero();
        verifyNoInteractions(bot);
    }

    @Test
    void privateChatAttendanceAndLogout() throws Exception {
        assertThat(chat(1, Map.of("text", "/login")).keyboard()).isEqualTo(Keyboard.LOGIN);
        linkChat();
        assertThat(chat(3, Map.of("text", "/start")).text()).contains("Lina");
        assertThat(chat(4, Map.of("text", "/checkout")).text()).contains("Check in first");
        assertThat(chat(5, Map.of("text", "/checkin")).keyboard()).isEqualTo(Keyboard.LOCATION);
        var point = Map.of("location", Map.of("latitude", site.getLatitude(),
            "longitude", site.getLongitude(), "horizontal_accuracy", 8));
        assertThat(chat(6, point).text()).contains("Checked in");
        assertThat(chat(6, point)).isNull();
        assertThat(chat(7, point).text()).contains("No current request");
        assertThat(chat(8, Map.of("text", "Check out")).keyboard()).isEqualTo(Keyboard.LOCATION);
        assertThat(chat(9, Map.of("location", Map.of("latitude", 0, "longitude", 0,
            "horizontal_accuracy", 5))).text()).contains("100 m");
        assertThat(attendanceRepo.findAll().get(0).getClockOutTime()).isNull();
        chat(10, Map.of("text", "/checkout"));
        assertThat(chat(11, point).text()).contains("Checked out");
        assertThat(attendanceRepo.count()).isEqualTo(1);
        var yesterday = java.time.LocalDate.now().minusDays(1);
        attendanceRepo.save(com.hrms.entity.Attendance.builder().user(nora).date(yesterday).build());
        assertThat(chat(12, Map.of("text", "/history")).text())
            .contains(java.time.LocalDate.now().toString()).doesNotContain(yesterday.toString());
        assertThat(chat(13, Map.of("text", "/logout")).keyboard()).isEqualTo(Keyboard.REMOVE);
        assertThat(tgLinkRepo.count()).isZero();
        assertThat(chat(14, Map.of("text", "/history")).keyboard()).isEqualTo(Keyboard.LOGIN);
    }

    @Test
    void rejectUnsafeLocationsAndProtectHistory() throws Exception {
        linkChat();
        var point = Map.of("latitude", site.getLatitude(), "longitude", site.getLongitude(), "horizontal_accuracy", 6);
        chat(3, Map.of("text", "Check in"));
        var link = tgLinkRepo.findByUserId(lina.getId()).orElseThrow();
        link.setLocationRequestedAt(Instant.now().minusSeconds(61));
        tgLinkRepo.save(link);
        assertThat(chat(4, Map.of("location", point)).text()).contains("No current request");
        chat(5, Map.of("text", "/checkin"));
        assertThat(chat(6, Map.of("location", point, "forward_origin", Map.of("type", "user")))).isNull();
        assertThat(chat(7, Map.of("location", Map.of("latitude", site.getLatitude(),
            "longitude", site.getLongitude()))).keyboard()).isEqualTo(Keyboard.PHONE);
        chat(8, Map.of("text", "/checkin"));
        chat(9, Map.of("text", "/cancel"));
        assertThat(chat(10, Map.of("location", point)).text()).contains("No current request");
        chat(11, Map.of("text", "/checkin"));
        assertThat(chat(12, Map.of("location", point, "date", Instant.now().minusSeconds(65).getEpochSecond()))).isNull();
        assertThat(chat(13, Map.of("text", "/gps")).keyboard()).isEqualTo(Keyboard.PHONE);
        assertThat(chat(14, Map.of("text", "/history", "chat", Map.of("type", "group", "id", -1)))).isNull();
        assertThat(chat(15, Map.of("text", "/history", "from", Map.of("id", 123)))).isNull();
        lina.setActive(false);
        userRepo.save(lina);
        assertThat(chat(16, Map.of("text", "History")).text()).contains("active employee");
        assertThat(attendanceRepo.count()).isZero();
    }

    private String login(String email, String password) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", email, "password", password))))
            .andExpect(status().isOk())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("token").asText();
    }

    private String buildSignedInitData(long telegramUserId, String username, long authDateEpoch, String botToken) throws Exception {
        String userJson = objectMapper.writeValueAsString(Map.of(
            "id", telegramUserId,
            "first_name", "Lina",
            "username", username
        ));
        Map<String, String> params = new TreeMap<>();
        params.put("auth_date", String.valueOf(authDateEpoch));
        params.put("query_id", "AAEAAAEtest");
        params.put("user", userJson);

        List<String> lines = new ArrayList<>();
        for (Map.Entry<String, String> e : params.entrySet()) {
            lines.add(e.getKey() + "=" + e.getValue());
        }
        String dataCheckString = String.join("\n", lines);

        Mac secretMac = Mac.getInstance("HmacSHA256");
        secretMac.init(new SecretKeySpec("WebAppData".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] secretKey = secretMac.doFinal(botToken.getBytes(StandardCharsets.UTF_8));

        Mac dataMac = Mac.getInstance("HmacSHA256");
        dataMac.init(new SecretKeySpec(secretKey, "HmacSHA256"));
        byte[] hashBytes = dataMac.doFinal(dataCheckString.getBytes(StandardCharsets.UTF_8));
        StringBuilder hex = new StringBuilder();
        for (byte b : hashBytes) hex.append(String.format("%02x", b));

        StringBuilder qs = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            qs.append(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8))
              .append("=")
              .append(URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
              .append("&");
        }
        qs.append("hash=").append(hex);
        return qs.toString();
    }

    @Test
    void fullTelegramLinkingMiniAppAttendanceIdempotencyDeactivationAndUnlinkFlow() throws Exception {
        // 0. Secrets redacted in properties toString
        assertThat(telegramProperties.toString()).doesNotContain(TEST_BOT_TOKEN);
        assertThat(telegramProperties.toString()).doesNotContain(TEST_WEBHOOK_SECRET);
        assertThat(telegramProperties.toString()).contains("[REDACTED]");

        // 1. Employee generates single-use link token
        MvcResult linkRes = mockMvc.perform(post("/api/v1/employee/telegram/link-token")
                .header("Authorization", "Bearer " + linaJwt))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.deepLink").value(org.hamcrest.Matchers.containsString("https://t.me/hrms_test_bot?start=")))
            .andReturn();
        String rawToken = objectMapper.readTree(linkRes.getResponse().getContentAsString()).get("token").asText();

        // Group chat linking rejected
        String groupUpdate = objectMapper.writeValueAsString(Map.of(
            "message", Map.of(
                "chat", Map.of("type", "group"),
                "from", Map.of("id", 777001L, "username", "lina_tg"),
                "text", "/start " + rawToken
            )
        ));
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", TEST_WEBHOOK_SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(groupUpdate))
            .andExpect(status().isBadRequest());

        // Wrong webhook secret rejected (401)
        String privateUpdate = objectMapper.writeValueAsString(Map.of(
            "message", Map.of(
                "chat", Map.of("type", "private"),
                "from", Map.of("id", 777001L, "username", "lina_tg"),
                "text", "/start " + rawToken
            )
        ));
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", "wrong-secret")
                .contentType(MediaType.APPLICATION_JSON)
                .content(privateUpdate))
            .andExpect(status().isUnauthorized());

        // Valid private chat link succeeds
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", TEST_WEBHOOK_SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(privateUpdate))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.linked").value(true));

        // Reusing the same single-use token is rejected (409)
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", TEST_WEBHOOK_SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(privateUpdate))
            .andExpect(status().isConflict());

        // Expired token is rejected (409)
        tgTokenRepo.save(TelegramLinkToken.builder()
            .tokenHash(TelegramService.sha256Hex("expired-token-xyz"))
            .user(nora)
            .expiresAt(Instant.now().minusSeconds(60))
            .createdAt(Instant.now().minusSeconds(400))
            .build());
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", TEST_WEBHOOK_SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "message", Map.of(
                        "chat", Map.of("type", "private"),
                        "from", Map.of("id", 777002L, "username", "nora_tg"),
                        "text", "/start expired-token-xyz"
                    )
                ))))
            .andExpect(status().isConflict());

        // Binding same Telegram ID 777001 to a second employee (Nora) is rejected (409)
        MvcResult noraTokenRes = mockMvc.perform(post("/api/v1/employee/telegram/link-token")
                .header("Authorization", "Bearer " + noraJwt))
            .andExpect(status().isOk())
            .andReturn();
        String noraRawToken = objectMapper.readTree(noraTokenRes.getResponse().getContentAsString()).get("token").asText();
        mockMvc.perform(post("/api/v1/telegram/webhook")
                .header("X-Telegram-Bot-Api-Secret-Token", TEST_WEBHOOK_SECRET)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of(
                    "message", Map.of(
                        "chat", Map.of("type", "private"),
                        "from", Map.of("id", 777001L, "username", "lina_tg"),
                        "text", "/start " + noraRawToken
                    )
                ))))
            .andExpect(status().isConflict());

        // 2. Forged Mini App initData rejected (401)
        String forgedInitData = buildSignedInitData(777001L, "lina_tg", Instant.now().getEpochSecond(), "wrong-bot-token");
        mockMvc.perform(post("/api/v1/telegram/mini-app/session")
                .header("X-Telegram-Init-Data", forgedInitData))
            .andExpect(status().isUnauthorized());

        // 3. Valid Mini App initData -> check-in + idempotent Telegram retry
        String validInitData = buildSignedInitData(777001L, "lina_tg", Instant.now().getEpochSecond(), TEST_BOT_TOKEN);
        String clockInBody = objectMapper.writeValueAsString(Map.of(
            "latitude", site.getLatitude(),
            "longitude", site.getLongitude(),
            "accuracyMeters", 15.0,
            "capturedAt", Instant.now().toString(),
            "idempotencyKey", "tg-retry-key-01"
        ));
        String exchange = "/api/v1/telegram/mini-app/session";
        String proofHeader = "X-Telegram-Init-Data";
        mockMvc.perform(post(exchange).header(proofHeader, validInitData + "&user=duplicate"))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(post(exchange).header(proofHeader, buildSignedInitData(777001L, "lina_tg",
            Instant.now().minusSeconds(1000).getEpochSecond(), TEST_BOT_TOKEN))).andExpect(status().isUnauthorized());
        var result = mockMvc.perform(post(exchange).header(proofHeader, validInitData))
            .andExpect(status().isOk()).andReturn();
        String session = objectMapper.readTree(result.getResponse().getContentAsString()).get("session").asText();
        mockMvc.perform(post(exchange).header(proofHeader, validInitData)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/telegram/mini-app/status").header(proofHeader, validInitData))
            .andExpect(status().isUnauthorized());

        MvcResult firstIn = mockMvc.perform(post("/api/v1/telegram/mini-app/clock-in")
                .header("X-Telegram-Session", session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(clockInBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.source").value("TELEGRAM"))
            .andExpect(jsonPath("$.checkInWorksiteName").value("Riverside Campus"))
            .andReturn();
        long attId = objectMapper.readTree(firstIn.getResponse().getContentAsString()).get("id").asLong();

        // Retry with same idempotencyKey returns same attendance record
        mockMvc.perform(post("/api/v1/telegram/mini-app/clock-in")
                .header("X-Telegram-Session", session)
                .contentType(MediaType.APPLICATION_JSON)
                .content(clockInBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(attId));
        assertThat(attendanceRepo.count()).isEqualTo(1);

        mockMvc.perform(post("/api/v1/telegram/mini-app/clock-out")
            .header("X-Telegram-Session", session).contentType(MediaType.APPLICATION_JSON)
            .content(clockInBody.replace("15.0", "101.0"))).andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/v1/telegram/mini-app/clock-out")
            .header("X-Telegram-Session", session).contentType(MediaType.APPLICATION_JSON)
            .content(clockInBody)).andExpect(status().isOk()).andExpect(jsonPath("$.clockOutTime").exists());

        // 4. Deactivated account is blocked from Mini App
        lina.setActive(false);
        userRepo.save(lina);
        mockMvc.perform(get("/api/v1/telegram/mini-app/status")
                .header("X-Telegram-Session", session))
            .andExpect(status().isForbidden());

        // 5. Reactivate and unlink -> Mini App access is revoked
        lina.setActive(true);
        userRepo.save(lina);
        mockMvc.perform(delete("/api/v1/employee/telegram/link")
                .header("Authorization", "Bearer " + linaJwt))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.linked").value(false));

        mockMvc.perform(get("/api/v1/telegram/mini-app/status")
                .header("X-Telegram-Session", session))
            .andExpect(status().isForbidden());
    }
}
