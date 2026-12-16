package com.hrms;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.config.AppTelegramProperties;
import com.hrms.entity.Role;
import com.hrms.entity.TelegramLinkToken;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.*;
import com.hrms.service.TelegramService;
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
