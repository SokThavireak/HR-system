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
public class TelegramBotApiClient {

    private static final Logger log = LoggerFactory.getLogger(TelegramBotApiClient.class);

    private final AppTelegramProperties telegramProperties;
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(5))
        .build();

    public void sendPrivateReply(Long chatId, String text, boolean includeAttendanceButton) {
        if (!telegramProperties.isReplyEnabled()
                || chatId == null
                || !StringUtils.hasText(telegramProperties.getBotToken())
                || !StringUtils.hasText(text)) {
            return;
        }

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", chatId);
            payload.put("text", text);
            if (includeAttendanceButton && StringUtils.hasText(telegramProperties.getMiniAppUrl())) {
                payload.put("reply_markup", Map.of(
                    "inline_keyboard", List.of(List.of(Map.of(
                        "text", "Open Attendance",
                        "web_app", Map.of("url", telegramProperties.getMiniAppUrl().trim())
                    )))
                ));
            }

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
}
