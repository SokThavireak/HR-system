package com.hrms.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrms.config.AppTelegramProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

/**
 * Verifies Telegram Mini App initData using Telegram's official HMAC-SHA256 algorithm:
 * secret_key = HMAC_SHA256(key="WebAppData", message=bot_token)
 * hash = HEX(HMAC_SHA256(key=secret_key, message=sorted_data_check_string))
 * Never trusts client-supplied Telegram user IDs outside cryptographically verified initData.
 */
@Component
@RequiredArgsConstructor
public class TelegramInitDataValidator {

    private static final String HMAC_SHA256 = "HmacSHA256";
    private static final String WEB_APP_DATA_KEY = "WebAppData";

    private final AppTelegramProperties telegramProperties;
    private final ObjectMapper objectMapper;

    public VerifiedTelegramUser validate(String initData) {
        if (!StringUtils.hasText(telegramProperties.getBotToken())) {
            throw new IllegalStateException("Telegram bot token is not configured on the server");
        }
        if (!StringUtils.hasText(initData)) {
            throw new BadCredentialsException("Missing Telegram Mini App initData");
        }

        Map<String, String> params = parseQueryString(initData);
        String receivedHash = params.remove("hash");
        if (!StringUtils.hasText(receivedHash)) {
            throw new BadCredentialsException("Missing hash in Telegram initData");
        }

        String authDateRaw = params.get("auth_date");
        if (!StringUtils.hasText(authDateRaw)) {
            throw new BadCredentialsException("Missing auth_date in Telegram initData");
        }
        long authDateEpoch;
        try {
            authDateEpoch = Long.parseLong(authDateRaw);
        } catch (NumberFormatException e) {
            throw new BadCredentialsException("Invalid auth_date in Telegram initData");
        }

        long nowEpoch = Instant.now().getEpochSecond();
        if (authDateEpoch < 1 || authDateEpoch > nowEpoch) {
            throw new BadCredentialsException("Telegram initData auth_date is in the future");
        }
        if (nowEpoch - authDateEpoch > telegramProperties.getInitDataMaxAgeSeconds()) {
            throw new BadCredentialsException("Telegram initData has expired; please reopen the Mini App");
        }

        List<String> sortedEntries = new ArrayList<>();
        params.entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .forEach(entry -> sortedEntries.add(entry.getKey() + "=" + entry.getValue()));
        String dataCheckString = String.join("\n", sortedEntries);

        byte[] secretKey = hmacSha256(
            WEB_APP_DATA_KEY.getBytes(StandardCharsets.UTF_8),
            telegramProperties.getBotToken().getBytes(StandardCharsets.UTF_8)
        );
        byte[] computedHashBytes = hmacSha256(secretKey, dataCheckString.getBytes(StandardCharsets.UTF_8));
        String computedHex = toHex(computedHashBytes);

        if (!MessageDigest.isEqual(
                computedHex.getBytes(StandardCharsets.UTF_8),
                receivedHash.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.UTF_8))) {
            throw new BadCredentialsException("Invalid Telegram Mini App signature");
        }

        String userJson = params.get("user");
        if (!StringUtils.hasText(userJson)) {
            throw new BadCredentialsException("Missing user payload in Telegram initData");
        }
        try {
            JsonNode userNode = objectMapper.readTree(userJson);
            if (!userNode.path("id").isIntegralNumber() || !userNode.path("id").canConvertToLong() || userNode.path("id").asLong() <= 0) {
                throw new BadCredentialsException("Missing Telegram user ID in verified initData");
            }
            long telegramUserId = userNode.get("id").asLong();
            String username = userNode.hasNonNull("username") ? userNode.get("username").asText() : null;
            String firstName = userNode.hasNonNull("first_name") ? userNode.get("first_name").asText() : null;
            String lastName = userNode.hasNonNull("last_name") ? userNode.get("last_name").asText() : null;
            return new VerifiedTelegramUser(telegramUserId, username, firstName, lastName, computedHex, authDateEpoch);
        } catch (BadCredentialsException e) {
            throw e;
        } catch (Exception e) {
            throw new BadCredentialsException("Malformed user payload in Telegram initData");
        }
    }

    // This password works only for the same verified, unconsumed Mini App launch.
    public String demoPassword(VerifiedTelegramUser verified, long employeeId) {
        String context = "hrms:telegram-demo:v1:" + employeeId + ":" + verified.proof();
        byte[] signature = hmacSha256(telegramProperties.getBotToken().getBytes(StandardCharsets.UTF_8),
            context.getBytes(StandardCharsets.UTF_8));
        return "tg-demo-" + Base64.getUrlEncoder().withoutPadding().encodeToString(signature);
    }

    private Map<String, String> parseQueryString(String query) {
        Map<String, String> result = new LinkedHashMap<>();
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int idx = pair.indexOf('=');
            if (idx <= 0) throw new BadCredentialsException("Malformed Telegram field");
            String key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
            if (key.isBlank() || result.putIfAbsent(key, value) != null) throw new BadCredentialsException("Duplicate Telegram field");
        }
        return result;
    }

    private static byte[] hmacSha256(byte[] key, byte[] message) {
        try {
            Mac mac = Mac.getInstance(HMAC_SHA256);
            mac.init(new SecretKeySpec(key, HMAC_SHA256));
            return mac.doFinal(message);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC-SHA256 computation failed", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    public record VerifiedTelegramUser(long telegramUserId, String username, String firstName, String lastName, String proof, long issuedAt) {}
}
