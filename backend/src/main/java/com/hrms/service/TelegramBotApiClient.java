package com.hrms.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.config.AppTelegramProperties;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Outbound Telegram Bot API client for sending non-sensitive private-chat
 * confirmations (e.g., after /start linking). Disabled by default unless
 * app.telegram.reply-enabled=true. Never logs bot tokens or raw credentials.
 */
@Component
@RequiredArgsConstructor
public class TelegramBotApiClient implements TelegramReminderSender {

    private static final Logger log = LoggerFactory.getLogger(TelegramBotApiClient.class);

    private final AppTelegramProperties telegramProperties;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    private static Map<String, String> button(String label) {
        return Map.of("text", label);
    }

    Map<String, Object> keyboard(TelegramChatService.Keyboard type) {
        return switch (type) {
            case MENU -> Map.of("resize_keyboard", true, "is_persistent", true, "keyboard", List.of(
                List.of(button("🟢 Check in"), button("🔴 Check out")),
                List.of(button("📊 Status"), button("📅 My Schedule")),
                List.of(button("📜 History"), button("📍 Check location")),
                List.of(button("🔔 Reminders"), button("🚪 Log out"))));
            // Telegram's request_location sends a single point. Keep it exclusive to /gps.
            case LIVE -> Map.of("resize_keyboard", true, "keyboard", List.of(List.of(button("Cancel"))));
            case LOCATION -> Map.of("resize_keyboard", true, "one_time_keyboard", true, "keyboard", List.of(
                List.of(Map.of("text", "Send current location", "request_location", true)),
                List.of(button("Cancel"))));
            case LOGIN -> Map.of("inline_keyboard", List.of(List.of(Map.of(
                "text", "Sign in", "web_app", Map.of("url",
                    telegramProperties.getMiniAppUrl().trim().replaceAll("(?<!:)/{2,}", "/"))))));
            case REMOVE -> Map.of("remove_keyboard", true);
        };
    }

    public void sendPrivateReply(Long chatId, TelegramChatService.Reply reply) {
        if (!telegramProperties.isReplyEnabled()
                || chatId == null
                || !StringUtils.hasText(telegramProperties.getBotToken())
                || reply == null) {
            return;
        }

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", chatId);
            payload.put("text", reply.text());
            if (reply.keyboard() != TelegramChatService.Keyboard.LOGIN
                    || telegramProperties.getMiniAppUrl().startsWith("https://"))
                payload.put("reply_markup", keyboard(reply.keyboard()));

            String json = objectMapper.writeValueAsString(payload);
            URI uri = URI.create("https://api.telegram.org/bot" + telegramProperties.getBotToken() + "/sendMessage");
            HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                log.warn("[Telegram] sendMessage returned HTTP status={}", response.statusCode());
            }
        } catch (Exception ex) {
            log.warn("[Telegram] Failed to send private chat reply: {}", ex.getClass().getSimpleName());
        }
    }

    @Override
    public SendResult sendMissedCheckoutReminder(Long chatId, String text, String statusWebAppUrl) {
        if (!telegramProperties.isReplyEnabled()
                || chatId == null
                || !StringUtils.hasText(telegramProperties.getBotToken())
                || !StringUtils.hasText(text)) {
            return new SendResult(Outcome.CONFIRMED_FAILURE, null, null, "Telegram outbound replies disabled or not configured");
        }
        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", chatId);
            payload.put("text", text);
            if (StringUtils.hasText(statusWebAppUrl) && statusWebAppUrl.startsWith("https://")) {
                String cleanUrl = statusWebAppUrl.trim().replaceAll("(?<!:)/{2,}", "/");
                payload.put("reply_markup", Map.of("inline_keyboard", List.of(List.of(Map.of(
                    "text", "Open Attendance Status",
                    "web_app", Map.of("url", cleanUrl)
                )))));
            }
            String json = objectMapper.writeValueAsString(payload);
            URI uri = URI.create("https://api.telegram.org/bot" + telegramProperties.getBotToken() + "/sendMessage");
            HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(8))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                Long msgId = null;
                try {
                    var node = objectMapper.readTree(response.body());
                    if (node.path("result").path("message_id").isIntegralNumber()) {
                        msgId = node.path("result").path("message_id").asLong();
                    }
                } catch (Exception ignored) {}
                return new SendResult(Outcome.SENT, status, msgId, "OK");
            }
            return new SendResult(Outcome.CONFIRMED_FAILURE, status, null, "HTTP_" + status);
        } catch (java.net.ConnectException ex) {
            return new SendResult(Outcome.CONFIRMED_FAILURE, null, null, "CONNECT_FAILED");
        } catch (java.net.http.HttpTimeoutException | java.net.SocketTimeoutException | java.io.EOFException ex) {
            return new SendResult(Outcome.DELIVERY_UNKNOWN, null, null, ex.getClass().getSimpleName());
        } catch (Exception ex) {
            return new SendResult(Outcome.DELIVERY_UNKNOWN, null, null, ex.getClass().getSimpleName());
        }
    }
}
