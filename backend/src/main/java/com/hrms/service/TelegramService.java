package com.hrms.service;

import com.hrms.config.AppTelegramProperties;
import com.hrms.entity.TelegramAccountLink;
import com.hrms.entity.TelegramLinkToken;
import com.hrms.entity.User;
import com.hrms.repository.TelegramAccountLinkRepository;
import com.hrms.repository.TelegramLinkTokenRepository;
import com.hrms.repository.UserRepository;
import com.hrms.security.TelegramInitDataValidator;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Manages short-lived, single-use Telegram private-chat linking tokens,
 * 1:1 Telegram-to-employee bindings, unlinking, and Mini App identity resolution.
 * Never logs bot tokens, webhook secrets, or raw link tokens.
 */
@Service
@RequiredArgsConstructor
public class TelegramService {

    private static final Logger log = LoggerFactory.getLogger(TelegramService.class);
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final TelegramLinkTokenRepository tokenRepo;
    private final TelegramAccountLinkRepository linkRepo;
    private final UserRepository userRepo;
    private final AppTelegramProperties telegramProperties;
    private final TelegramInitDataValidator initDataValidator;

    @Transactional
    public Map<String, Object> generateLinkToken(Long userId) {
        User user = userRepo.findById(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new AccessDeniedException("Deactivated accounts cannot link Telegram");
        }

        // Invalidate any previously issued unused tokens for this user
        Instant now = Instant.now();
        List<TelegramLinkToken> previous = tokenRepo.findByUserIdAndUsedAtIsNull(userId);
        for (TelegramLinkToken old : previous) {
            old.setUsedAt(now);
            tokenRepo.save(old);
        }

        byte[] rawBytes = new byte[24];
        SECURE_RANDOM.nextBytes(rawBytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(rawBytes);
        String tokenHash = sha256Hex(rawToken);
        Instant expiresAt = now.plusSeconds(telegramProperties.getLinkTtlSeconds());

        tokenRepo.save(TelegramLinkToken.builder()
            .tokenHash(tokenHash)
            .user(user)
            .expiresAt(expiresAt)
            .createdAt(now)
            .build());

        String botUsername = telegramProperties.getBotUsername();
        String deepLink = "https://t.me/" + botUsername + "?start=" + rawToken;
        log.info("[Telegram] Issued single-use link token for userId={} expiresAt={}", userId, expiresAt);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("deepLink", deepLink);
        result.put("token", rawToken);
        result.put("botUsername", botUsername);
        result.put("expiresAt", expiresAt.toString());
        result.put("ttlSeconds", telegramProperties.getLinkTtlSeconds());
        return result;
    }

    @Transactional
    public Map<String, Object> consumePrivateChatStartLink(String rawToken,
                                                           Long telegramUserId,
                                                           String telegramUsername,
                                                           String chatType) {
        if (!"private".equalsIgnoreCase(chatType)) {
            throw new IllegalArgumentException("Telegram account linking is only permitted in a private chat with the bot");
        }
        if (!StringUtils.hasText(rawToken) || telegramUserId == null) {
            throw new IllegalArgumentException("Valid link token and Telegram user ID are required");
        }

        String tokenHash = sha256Hex(rawToken.trim());
        TelegramLinkToken token = tokenRepo.findByTokenHashForUpdate(tokenHash)
            .orElseThrow(() -> new BadCredentialsException("Invalid or unrecognized Telegram link token"));

        Instant now = Instant.now();
        if (token.getUsedAt() != null) {
            throw new IllegalStateException("This Telegram link has already been used. Please generate a new link.");
        }
        if (now.isAfter(token.getExpiresAt())) {
            throw new IllegalStateException("This Telegram link has expired. Please generate a new link.");
        }

        User user = userRepo.findById(token.getUser().getId())
            .orElseThrow(() -> new RuntimeException("User not found"));
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new AccessDeniedException("This HR_System account is deactivated and cannot be linked");
        }

        // Enforce 1:1 active binding: one Telegram ID -> one HR_System account
        linkRepo.findByTelegramUserIdAndActiveTrue(telegramUserId).ifPresent(existing -> {
            if (!existing.getUser().getId().equals(user.getId())) {
                throw new IllegalStateException("This Telegram account is already linked to another HR_System employee");
            }
        });
        linkRepo.findByUserIdAndActiveTrue(user.getId()).ifPresent(existing -> {
            if (!existing.getTelegramUserId().equals(telegramUserId)) {
                throw new IllegalStateException("This HR_System account is already linked to another Telegram user. Unlink first.");
            }
        });

        token.setUsedAt(now);
        tokenRepo.save(token);

        TelegramAccountLink link = linkRepo.findByUserId(user.getId()).orElseGet(() ->
            TelegramAccountLink.builder().user(user).build());
        link.setTelegramUserId(telegramUserId);
        link.setTelegramUsername(telegramUsername);
        link.setLinkedAt(now);
        link.setActive(true);
        linkRepo.save(link);

        log.info("[Telegram] Linked HR_System userId={} to Telegram account", user.getId());

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("linked", true);
        response.put("employeeName", user.getFirstName() + " " + user.getLastName());
        response.put("worksiteAssigned", user.getWorksite() != null);
        response.put("worksiteName", user.getWorksite() != null ? user.getWorksite().getName() : null);
        return response;
    }

    @Transactional
    public void unlinkTelegram(Long userId) {
        linkRepo.findByUserId(userId).ifPresent(link -> {
            linkRepo.delete(link);
            log.info("[Telegram] Unlinked Telegram account for userId={}", userId);
        });
    }

    public Map<String, Object> getLinkStatus(Long userId) {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("botUsername", telegramProperties.getBotUsername());
        linkRepo.findByUserIdAndActiveTrue(userId).ifPresentOrElse(link -> {
            status.put("linked", true);
            status.put("telegramUsername", link.getTelegramUsername());
            status.put("linkedAt", link.getLinkedAt().toString());
        }, () -> {
            status.put("linked", false);
            status.put("telegramUsername", null);
            status.put("linkedAt", null);
        });
        return status;
    }

    public User resolveActiveLinkedUser(String initData) {
        TelegramInitDataValidator.VerifiedTelegramUser verified = initDataValidator.validate(initData);
        TelegramAccountLink link = linkRepo.findByTelegramUserIdAndActiveTrue(verified.telegramUserId())
            .orElseThrow(() -> new AccessDeniedException(
                "Telegram account is not linked to an active HR_System employee. Generate a link in HR_System first."));
        User user = link.getUser();
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new AccessDeniedException("This HR_System account is deactivated");
        }
        return user;
    }

    public boolean verifyWebhookSecret(String headerSecret) {
        String expected = telegramProperties.getWebhookSecret();
        if (!StringUtils.hasText(expected) || !StringUtils.hasText(headerSecret)) {
            return false;
        }
        return MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.UTF_8),
            headerSecret.getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
