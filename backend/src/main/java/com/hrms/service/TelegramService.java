package com.hrms.service;

import com.hrms.config.AppTelegramProperties;
import com.hrms.entity.TelegramAccountLink;
import com.hrms.entity.TelegramLinkToken;
import com.hrms.entity.User;
import com.hrms.repository.TelegramAccountLinkRepository;
import com.hrms.repository.TelegramDemoAccessRepository;
import com.hrms.repository.TelegramLinkTokenRepository;
import com.hrms.repository.UserRepository;
import com.hrms.security.TelegramInitDataValidator;
import com.hrms.security.TelegramInitDataValidator.VerifiedTelegramUser;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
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
import java.util.Optional;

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
    private static final String DEMO_EMAIL = "bot.employee@example.test";

    private final com.hrms.repository.TelegramSessionRepository sessions;
    private final TelegramDemoAccessRepository demoAccess;

    private void requireConfigured() {
        if (!StringUtils.hasText(telegramProperties.getBotToken())
                || !StringUtils.hasText(telegramProperties.getWebhookSecret())
                || !telegramProperties.getBotUsername().matches("[A-Za-z0-9_]{5,32}"))
            throw new IllegalStateException("Telegram linking is not configured");
    }

    private final TelegramLinkTokenRepository tokenRepo;
    private final TelegramAccountLinkRepository linkRepo;
    private final UserRepository userRepo;
    private final AppTelegramProperties telegramProperties;
    private final TelegramInitDataValidator initDataValidator;
    private final AuthenticationManager authentication;
    private final TelegramLoginLimiter loginLimiter;
    private final AttendanceReceiptService receiptService;

    @Transactional
    public Map<String, Object> generateLinkToken(Long userId) {
        requireConfigured();
        User user = userRepo.findByIdForUpdate(userId)
            .orElseThrow(() -> new RuntimeException("User not found"));
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new AccessDeniedException("Deactivated accounts cannot link Telegram");
        }

        // Invalidate any previously issued unused tokens for this user
        requireEmployee(user);
        if (linkRepo.findByUserIdAndActiveTrue(userId).isPresent())
            throw new IllegalStateException("Unlink before creating a new link");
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
        if (!StringUtils.hasText(rawToken) || telegramUserId == null || telegramUserId <= 0) {
            throw new IllegalArgumentException("Valid link token and Telegram user ID are required");
        }

        String tokenHash = sha256Hex(rawToken.trim());
        requireConfigured();
        Long owner = tokenRepo.owner(tokenHash).orElseThrow(() -> new BadCredentialsException("Invalid Telegram link"));
        User user = userRepo.findByIdForUpdate(owner).orElseThrow();
        requireEmployee(user);
        TelegramLinkToken token = tokenRepo.findByTokenHashForUpdate(tokenHash)
            .orElseThrow(() -> new BadCredentialsException("Invalid or unrecognized Telegram link token"));

        Instant now = Instant.now();
        if (token.getUsedAt() != null) {
            throw new IllegalStateException("This Telegram link has already been used. Please generate a new link.");
        }
        if (!now.isBefore(token.getExpiresAt())) {
            throw new IllegalStateException("This Telegram link has expired. Please generate a new link.");
        }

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

        // Never inherit reminder consent from a prior link or pre-link state
        user.setTelegramRemindersEnabled(null);
        user.setTelegramRemindersConsentAt(null);
        userRepo.save(user);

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
        User user = userRepo.findByIdForUpdate(userId).orElseThrow();
        user.setTelegramRemindersEnabled(null);
        user.setTelegramRemindersConsentAt(null);
        userRepo.save(user);
        tokenRepo.findByUserIdAndUsedAtIsNull(userId).forEach(token -> token.setUsedAt(Instant.now()));
        linkRepo.findByUserId(userId).ifPresent(link -> {
            linkRepo.delete(link);
            log.info("[Telegram] Unlinked Telegram account for userId={}", userId);
        });
    }

    @Transactional
    public boolean updateReminderPreference(Long userId, boolean enabled) {
        User user = userRepo.findByIdForUpdate(userId).orElseThrow();
        requireEmployee(user);
        if (enabled && linkRepo.findByUserIdAndActiveTrue(userId).isEmpty()) {
            throw new IllegalStateException("Link your Telegram account before enabling missed-checkout reminders");
        }
        user.setTelegramRemindersEnabled(enabled);
        user.setTelegramRemindersConsentAt(enabled ? Instant.now() : null);
        userRepo.save(user);
        return enabled;
    }

    public Map<String, Object> getLinkStatus(Long userId) {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("botUsername", telegramProperties.getBotUsername());
        Boolean remindersEnabled = userRepo.findById(userId)
            .map(u -> {
                if (Boolean.FALSE.equals(u.getTelegramRemindersEnabled())) return Boolean.FALSE;
                if (Boolean.TRUE.equals(u.getTelegramRemindersEnabled()) && u.getTelegramRemindersConsentAt() != null) {
                    return Boolean.TRUE;
                }
                return null;
            })
            .orElse(null);
        status.put("remindersEnabled", remindersEnabled);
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

    static void requireEmployee(User user) {
        if (DEMO_EMAIL.equalsIgnoreCase(user.getEmail()) && !demoSite(user)) {
            throw new AccessDeniedException("Demo site required");
        }
        if (!Boolean.TRUE.equals(user.getActive())
                || !SiteAccess.onlyRole(user, com.hrms.entity.Role.RoleName.ROLE_EMPLOYEE))
            throw new AccessDeniedException("Active employee required");
    }

    @Transactional
    public Map<String, Object> exchange(String initData) {
        requireConfigured();
        var verified = initDataValidator.validate(initData);
        String proof = unusedProof(verified);
        var link = linkRepo.findByTelegramUserIdAndActiveTrue(verified.telegramUserId()).orElse(null);
        if (link == null) {
            String account = StringUtils.hasText(verified.username()) ? "@" + verified.username()
                : "Telegram ID " + verified.telegramUserId();
            Map<String, Object> response = new LinkedHashMap<>();
            response.put("loginRequired", true);
            response.put("account", account);
            demoEmployee(verified).filter(user -> linkRepo.findByUserIdAndActiveTrue(user.getId()).isEmpty())
                .ifPresent(user -> response.put("demo", Map.of("username", DEMO_EMAIL,
                    "password", initDataValidator.demoPassword(verified, user.getId()))));
            return response;
        }
        requireEmployee(link.getUser());
        if (verified.issuedAt() < link.getLinkedAt().getEpochSecond())
            throw new BadCredentialsException("Reopen the Mini App to sign in");
        String statusToken = generateSessionToken();
        consumeProof(proof, statusToken, link);
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("linked", true);
        response.put("statusToken", statusToken);
        response.put("receipt", receiptService.getReceipt(link.getUser()));
        return response;
    }

    @Transactional(readOnly = true)
    public User resolveMiniAppEmployee(String statusToken) {
        requireConfigured();
        if (!StringUtils.hasText(statusToken)) {
            throw new BadCredentialsException("Missing Telegram status session token");
        }
        String hash = sha256Hex(statusToken.trim());
        var session = sessions.findBySessionHash(hash)
            .orElseThrow(() -> new BadCredentialsException("Invalid or expired Telegram status session"));
        if (session.getExpiresAt() == null || !Instant.now().isBefore(session.getExpiresAt())) {
            throw new BadCredentialsException("Telegram status session expired. Reopen the Mini App.");
        }
        TelegramAccountLink link = linkRepo.findByUserIdAndActiveTrue(session.getUserId())
            .filter(l -> l.getId().equals(session.getLinkId()))
            .orElseThrow(() -> new AccessDeniedException("Telegram link is no longer active"));
        requireEmployee(link.getUser());
        return link.getUser();
    }

    @Transactional(readOnly = true)
    public com.hrms.dto.AttendanceReceiptResponse getMiniAppStatus(String statusToken) {
        return receiptService.getReceipt(resolveMiniAppEmployee(statusToken));
    }

    public record LoginResult(long telegramId, String firstName) {}

    private static boolean demoSite(User user) {
        return user.getWorksite() != null && Boolean.TRUE.equals(user.getWorksite().getActive())
            && "Demo HR Worksite".equals(user.getWorksite().getName());
    }

    private Optional<User> demoEmployee(VerifiedTelegramUser verified) {
        return demoAccess.findByTelegramUserId(verified.telegramUserId())
            .flatMap(grant -> userRepo.findById(grant.getUserId()))
            .filter(user -> DEMO_EMAIL.equals(user.getEmail()) && "910901".equals(user.getEmployeeId()))
            .filter(TelegramService::demoSite)
            .filter(user -> Boolean.TRUE.equals(user.getActive())
                && SiteAccess.onlyRole(user, com.hrms.entity.Role.RoleName.ROLE_EMPLOYEE));
    }

    @Transactional
    public LoginResult login(String initData, String username, String password) {
        requireConfigured();
        var verified = initDataValidator.validate(initData);
        String proof = unusedProof(verified);
        long sender = verified.telegramUserId();
        if (!StringUtils.hasText(username) || username.length() > 255
                || !StringUtils.hasText(password) || password.length() > 1024)
            throw new IllegalArgumentException("Enter your work email or employee ID and password.");
        loginLimiter.check(sender);
        String identifier = username.strip();
        String email = identifier.contains("@") ? identifier :
            userRepo.findByEmployeeId(identifier).map(User::getEmail).orElse("");
        Optional<User> demo = DEMO_EMAIL.equals(identifier) && password.startsWith("tg-demo-")
            ? demoEmployee(verified).filter(u -> MessageDigest.isEqual(
                initDataValidator.demoPassword(verified, u.getId()).getBytes(StandardCharsets.UTF_8),
                password.getBytes(StandardCharsets.UTF_8)))
            : Optional.empty();
        if (demo.isEmpty()) {
            try {
                authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(email, password));
            } catch (AuthenticationException invalid) {
                throw new BadCredentialsException("Check your work email or employee ID and password.");
            }
        }
        User user = demo.or(() -> userRepo.findByEmail(email)).flatMap(u -> userRepo.findByIdForUpdate(u.getId()))
            .orElseThrow(() -> new BadCredentialsException("Sign in again."));
        requireEmployee(user);
        if (linkRepo.findByTelegramUserIdAndActiveTrue(sender).isPresent()
                || linkRepo.findByUserIdAndActiveTrue(user.getId()).isPresent())
            throw new IllegalStateException("Account already connected. Use /logout or unlink Telegram in My Profile first.");

        Instant now = Instant.now();
        // Never inherit reminder consent from a prior link or pre-link state
        user.setTelegramRemindersEnabled(null);
        user.setTelegramRemindersConsentAt(null);
        userRepo.save(user);
        tokenRepo.findByUserIdAndUsedAtIsNull(user.getId()).forEach(token -> token.setUsedAt(now));
        var link = linkRepo.save(TelegramAccountLink.builder().user(user).telegramUserId(sender)
            .telegramUsername(verified.username()).linkedAt(now).build());
        consumeProof(proof, link);
        return new LoginResult(sender, user.getFirstName());
    }

    private String unusedProof(VerifiedTelegramUser verified) {
        String proof = sha256Hex(verified.proof());
        if (sessions.existsByProofHash(proof))
            throw new BadCredentialsException("Reopen the Mini App to sign in");
        return proof;
    }

    private String generateSessionToken() {
        byte[] rawBytes = new byte[24];
        SECURE_RANDOM.nextBytes(rawBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(rawBytes);
    }

    // Keep a replay marker in the existing table. No bearer credential leaves the server on login.
    private void consumeProof(String proof, TelegramAccountLink link) {
        consumeProof(proof, null, link);
    }

    private void consumeProof(String proof, String statusToken, TelegramAccountLink link) {
        Instant expires = Instant.now().plusSeconds(telegramProperties.getInitDataMaxAgeSeconds());
        String sessionHash = StringUtils.hasText(statusToken) ? sha256Hex(statusToken) : sha256Hex("login:" + proof);
        sessions.saveAndFlush(new com.hrms.entity.TelegramSession(
            proof, sessionHash, link, expires));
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
