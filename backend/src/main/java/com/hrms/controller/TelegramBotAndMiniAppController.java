package com.hrms.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.hrms.service.TelegramBotApiClient;
import com.hrms.service.TelegramChatService;
import com.hrms.service.TelegramChatService.Keyboard;
import com.hrms.service.TelegramChatService.Reply;
import com.hrms.service.TelegramService;
import com.hrms.service.TelegramLoginLimiter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/telegram")
@RequiredArgsConstructor
public class TelegramBotAndMiniAppController {

    private final TelegramService telegramService;
    private final TelegramBotApiClient botApiClient;
    private final TelegramChatService chat;
    private final com.hrms.repository.AttendanceRepository attendanceRepo;
    private final com.hrms.repository.AttendanceCorrectionRepository correctionRepo;
    private final com.hrms.service.AttendanceService attendanceService;
    private final AttendanceCorrectionController correctionController;

    @PostMapping("/webhook")
    public ResponseEntity<Map<String, Object>> handleWebhook(
            @RequestHeader(value = "X-Telegram-Bot-Api-Secret-Token", required = false) String secretHeader,
            @RequestBody JsonNode update) {
        if (!telegramService.verifyWebhookSecret(secretHeader)) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "Invalid Telegram webhook secret"));
        }
        var ignored = ResponseEntity.<Map<String, Object>>ok(Map.of("ok", true, "ignored", true));
        boolean edited = update.has("edited_message");
        JsonNode message = update.path(edited ? "edited_message" : "message");
        // Edited text must never issue a command, log in, or create a location request.
        if (edited && (!message.path("location").isObject() || message.has("text")
                || !message.path("edit_date").isIntegralNumber())) return ignored;
        if (!message.hasNonNull("text") && !message.hasNonNull("location")) return ignored;
        String type = message.path("chat").path("type").asText();
        long sender = message.path("from").path("id").asLong();
        long chatId = message.path("chat").path("id").asLong();
        String text = message.path("text").asText("").strip();
        boolean linking = text.startsWith("/start ");
        if (!"private".equals(type)) {
            if (linking) return ResponseEntity.badRequest().body(Map.of("error", "Private chat required"));
            return ignored;
        }
        if (sender <= 0 || message.path("from").path("is_bot").asBoolean()
                || (chatId != sender && message.path("chat").has("id"))
                || message.has("forward_origin") || message.has("forward_date")) return ignored;

        if (linking) {
            try {
                var result = telegramService.consumePrivateChatStartLink(text.substring(7).strip(), sender,
                    message.path("from").path("username").asText(null), type);
                if (chatId == sender) botApiClient.sendPrivateReply(chatId,
                    TelegramChatService.welcome((String) result.get("employeeName")));
                return ResponseEntity.ok(result);
            } catch (AuthenticationException | AccessDeniedException | IllegalStateException | IllegalArgumentException ex) {
                if (chatId != sender) throw ex;
                botApiClient.sendPrivateReply(chatId, new Reply(
                    "This link could not be used. Send /login to sign in here.", Keyboard.LOGIN));
                return ignored;
            }
        }
        if (chatId != sender) return ignored;
        Reply reply;
        try {
            reply = chat.handle(sender, message, edited);
        } catch (AccessDeniedException denied) {
            reply = new Reply("An active employee account is required. Contact HR or use /logout.", Keyboard.REMOVE);
        } catch (IllegalArgumentException | IllegalStateException rejected) {
            reply = new Reply(rejected.getMessage() + "\nUse /checkin or /checkout to try again.", Keyboard.MENU);
        }
        if (reply == null) return ignored;
        botApiClient.sendPrivateReply(chatId, reply);
        return ResponseEntity.ok(Map.of("ok", true));
    }

    @lombok.Getter
    @lombok.Setter
    public static class LoginRequest {
        private String username;
        @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.WRITE_ONLY)
        private String password;
    }

    @PostMapping("/mini-app/login")
    public ResponseEntity<Map<String, Object>> login(
            @RequestHeader(value = "X-Telegram-Init-Data", required = false) String proof,
            @RequestBody LoginRequest request) {
        try {
            var result = telegramService.login(proof, request.getUsername(), request.getPassword());
            botApiClient.sendPrivateReply(result.telegramId(), TelegramChatService.welcome(result.firstName()));
            return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(Map.of("linked", true));
        } catch (TelegramLoginLimiter.TooManyAttempts limited) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("error", "Too many attempts. Wait a minute before signing in again."));
        }
    }

    @PostMapping("/mini-app/session")
    public ResponseEntity<Map<String, Object>> exchange(@RequestHeader(value = "X-Telegram-Init-Data", required = false) String proof) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(telegramService.exchange(proof));
    }

    @GetMapping("/mini-app/status")
    public ResponseEntity<com.hrms.dto.AttendanceReceiptResponse> miniAppStatus(
            @RequestHeader(value = "X-Telegram-Status-Token", required = false) String statusToken) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(telegramService.getMiniAppStatus(statusToken));
    }

    @GetMapping("/mini-app/history")
    public ResponseEntity<java.util.List<com.hrms.dto.AttendanceResponse>> miniAppHistory(
            @RequestHeader(value = "X-Telegram-Status-Token", required = false) String statusToken,
            @RequestParam(defaultValue = "2025-01-01") java.time.LocalDate from,
            @RequestParam(defaultValue = "2027-12-31") java.time.LocalDate to) {
        var user = telegramService.resolveMiniAppEmployee(statusToken);
        java.time.Instant now = attendanceService.nowInstant();
        var myCorrections = correctionRepo.findByUserIdOrderByIdDesc(user.getId());
        var list = attendanceRepo.findByUserIdAndDateBetweenOrderByDateDesc(user.getId(), from, to)
            .stream()
            .map(row -> {
                String corrStatus = myCorrections.stream()
                    .filter(c -> java.util.Objects.equals(c.getOriginalId(), row.getId())
                        || java.util.Objects.equals(c.getWorkday(), row.getDate()))
                    .map(com.hrms.entity.AttendanceCorrection::getStatus)
                    .findFirst()
                    .orElse(null);
                return com.hrms.dto.AttendanceResponse.from(row, now, corrStatus);
            })
            .toList();
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(list);
    }

    @GetMapping("/mini-app/corrections")
    public ResponseEntity<java.util.List<com.hrms.dto.AttendanceCorrectionResponse>> miniAppCorrections(
            @RequestHeader(value = "X-Telegram-Status-Token", required = false) String statusToken) {
        var user = telegramService.resolveMiniAppEmployee(statusToken);
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(correctionController.listEmployeeCorrections(user.getId()));
    }

    @PostMapping("/mini-app/corrections")
    public ResponseEntity<com.hrms.dto.AttendanceCorrectionResponse> miniAppSubmitCorrection(
            @RequestHeader(value = "X-Telegram-Status-Token", required = false) String statusToken,
            @RequestBody AttendanceCorrectionController.EmployeeRequest input) {
        var user = telegramService.resolveMiniAppEmployee(statusToken);
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
            .body(correctionController.submitEmployeeCorrection(user, input));
    }
}
