package com.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.hrms.dto.AttendanceResponse;
import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.dto.UserSummaryResponse;
import com.hrms.entity.Attendance;
import com.hrms.entity.User;
import com.hrms.service.AttendanceService;
import com.hrms.service.TelegramBotApiClient;
import com.hrms.service.TelegramService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/telegram")
@RequiredArgsConstructor
public class TelegramBotAndMiniAppController {

    private final TelegramService telegramService;
    private final AttendanceService attendanceService;
    private final TelegramBotApiClient botApiClient;

    /**
     * Receives Telegram Bot webhook updates for private-chat /start <token> account linking.
     * Protected by X-Telegram-Bot-Api-Secret-Token verified in constant time.
     */
    @PostMapping("/webhook")
    public ResponseEntity<Map<String, Object>> handleWebhook(
            @RequestHeader(value = "X-Telegram-Bot-Api-Secret-Token", required = false) String secretHeader,
            @RequestBody JsonNode update) {
        if (!telegramService.verifyWebhookSecret(secretHeader)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Invalid Telegram webhook secret"));
        }

        JsonNode message = update != null ? update.get("message") : null;
        if (message == null || !message.hasNonNull("text")) {
            return ResponseEntity.ok(Map.of("ok", true, "ignored", true));
        }

        String text = message.get("text").asText("").trim();
        String chatType = message.has("chat") && message.get("chat").hasNonNull("type")
            ? message.get("chat").get("type").asText() : "";
        Long chatId = message.has("chat") && message.get("chat").hasNonNull("id")
            ? message.get("chat").get("id").asLong() : null;

        if (!text.startsWith("/start ")) {
            if ("private".equalsIgnoreCase(chatType) && chatId != null) {
                botApiClient.sendPrivateReply(
                    chatId,
                    "Use the Attendance menu button to check in or check out. To link your account, open Profile in HR_System and create a one-time link.",
                    true
                );
            }
            return ResponseEntity.ok(Map.of("ok", true, "ignored", true));
        }

        String[] parts = text.split("\\s+", 2);
        String token = parts.length > 1 ? parts[1].trim() : "";
        Long telegramUserId = message.has("from") && message.get("from").hasNonNull("id")
            ? message.get("from").get("id").asLong() : null;
        String telegramUsername = message.has("from") && message.get("from").hasNonNull("username")
            ? message.get("from").get("username").asText() : null;

        Map<String, Object> result = telegramService.consumePrivateChatStartLink(
            token, telegramUserId, telegramUsername, chatType);
        if (chatId != null) {
            botApiClient.sendPrivateReply(
                chatId,
                "Your Telegram account is now linked to HR_System. Refresh your Profile page, then open the Attendance menu to check in or check out.",
                true
            );
        }
        return ResponseEntity.ok(result);
    }

    /**
     * Returns Mini App attendance status for the cryptographically verified Telegram user.
     */
    @PostMapping("/mini-app/session")
    public Map<String, Object> exchange(@RequestHeader(value = "X-Telegram-Init-Data", required = false) String proof) {
        return telegramService.exchange(proof);
    }

    @org.springframework.transaction.annotation.Transactional
    @GetMapping("/mini-app/status")
    public ResponseEntity<Map<String, Object>> getMiniAppStatus(
            @RequestHeader(value = "X-Telegram-Session", required = false) String session) {
        User user = telegramService.resolveActiveLinkedUser(session);
        Attendance today = attendanceService.findByUserAndDate(user.getId(), LocalDate.now());

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("employee", UserSummaryResponse.from(user));
        boolean assigned = user.getWorksite() != null && Boolean.TRUE.equals(user.getWorksite().getActive());
        resp.put("worksiteAssigned", assigned);
        resp.put("worksiteNotice", !assigned
            ? "You are not assigned to a worksite yet. Please contact your Super Admin to assign your worksite."
            : null);
        resp.put("today", AttendanceResponse.from(today));
        return ResponseEntity.ok(resp);
    }

    /**
     * Mini App check-in: verifies Telegram initData on the server (ignoring any client-supplied user ID)
     * and delegates to the single authoritative AttendanceService.
     */
    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/mini-app/clock-in")
    public ResponseEntity<AttendanceResponse> miniAppClockIn(
            @RequestHeader(value = "X-Telegram-Session", required = false) String session,
            @RequestBody(required = false) LocationAttendanceRequest req) {
        User user = telegramService.resolveActiveLinkedUser(session);
        return ResponseEntity.ok(AttendanceResponse.from(
            attendanceService.clockIn(user.getId(), req, "TELEGRAM")));
    }

    /**
     * Mini App check-out: verifies Telegram initData on the server and delegates to AttendanceService.
     */
    @org.springframework.transaction.annotation.Transactional
    @PostMapping("/mini-app/clock-out")
    public ResponseEntity<AttendanceResponse> miniAppClockOut(
            @RequestHeader(value = "X-Telegram-Session", required = false) String session,
            @RequestBody(required = false) LocationAttendanceRequest req) {
        User user = telegramService.resolveActiveLinkedUser(session);
        return ResponseEntity.ok(AttendanceResponse.from(
            attendanceService.clockOut(user.getId(), req, "TELEGRAM")));
    }
}
