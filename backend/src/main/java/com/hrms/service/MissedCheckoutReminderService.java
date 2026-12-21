package com.hrms.service;

import com.hrms.config.AppAttendanceProperties;
import com.hrms.config.AppTelegramProperties;
import com.hrms.entity.Attendance;
import com.hrms.entity.MissedCheckoutReminder;
import com.hrms.entity.MissedCheckoutReminder.DeliveryStatus;
import com.hrms.entity.TelegramAccountLink;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.MissedCheckoutReminderRepository;
import com.hrms.repository.TelegramAccountLinkRepository;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorksiteRepository;
import com.hrms.service.TelegramReminderSender.Outcome;
import com.hrms.service.TelegramReminderSender.SendResult;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * Durable, concurrency-safe missed-checkout Telegram reminder processor (F5).
 *
 * Guarantees:
 * - Only scheduled open shifts strictly past scheduledEndAt + graceMinutes are eligible.
 * - Unscheduled rows and historical rows without schedules never trigger reminders.
 * - Uses unique per-shift claim (attendance_id) in REQUIRES_NEW transactions so concurrent
 *   workers, repeated scheduler runs, and restarts do not send duplicates.
 * - Rechecks shift open state, employee active status, reminder preference, worksite active
 *   status, and active Telegram link immediately before calling the sender.
 * - Distinguishes confirmed failure (bounded retry with backoff for transient errors;
 *   no retry for permanent 4xx) from unknown delivery outcome (DELIVERY_UNKNOWN: never
 *   auto-resent to prevent duplicate phone notifications).
 * - Never includes raw coordinates, bot tokens, or unnecessary personal details.
 */
@Service
@RequiredArgsConstructor
public class MissedCheckoutReminderService {

    private static final Logger log = LoggerFactory.getLogger(MissedCheckoutReminderService.class);
    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_BACKOFF_SECONDS = 300;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final AttendanceRepository attendanceRepo;
    private final MissedCheckoutReminderRepository reminderRepo;
    private final TelegramAccountLinkRepository linkRepo;
    private final UserRepository userRepo;
    private final WorksiteRepository worksiteRepo;
    private final TelegramReminderSender sender;
    private final AppTelegramProperties telegramProperties;
    private final PlatformTransactionManager txManager;
    private final Clock clock;

    @Value("${app.attendance.reminders.enabled:false}")
    private boolean schedulerEnabled;

    public record RunSummary(int inspected, int claimed, int sent, int suppressed, int failed, int deliveryUnknown) {}

    @Scheduled(fixedDelayString = "${app.attendance.reminders.poll-ms:60000}")
    public void scheduledPoll() {
        if (!schedulerEnabled) {
            return;
        }
        processDueReminders("scheduler-" + ProcessHandle.current().pid());
    }

    public RunSummary processDueReminders(String workerId) {
        String effectiveWorker = StringUtils.hasText(workerId) ? workerId : "worker-default";
        Instant now = clock.instant();
        List<Attendance> openScheduled = attendanceRepo.findAllOpenScheduled();
        int inspected = 0;
        int claimed = 0;
        int sent = 0;
        int suppressed = 0;
        int failed = 0;
        int unknown = 0;

        for (Attendance candidate : openScheduled) {
            if (!candidate.isOverdueAt(now)) {
                continue;
            }
            inspected++;
            String outcome = processSingleShift(candidate.getId(), effectiveWorker);
            switch (outcome) {
                case "SENT" -> { claimed++; sent++; }
                case "SUPPRESSED" -> { claimed++; suppressed++; }
                case "FAILED" -> { claimed++; failed++; }
                case "DELIVERY_UNKNOWN" -> { claimed++; unknown++; }
                default -> {}
            }
        }
        return new RunSummary(inspected, claimed, sent, suppressed, failed, unknown);
    }

    public String processSingleShift(Long attendanceId, String workerId) {
        TransactionTemplate txNew = new TransactionTemplate(txManager);
        txNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        // Step 1: Concurrency-safe atomic claim
        Long reminderId;
        try {
            reminderId = txNew.execute(status -> tryClaimShift(attendanceId, workerId));
        } catch (DataIntegrityViolationException race) {
            log.debug("[Reminder] Concurrent claim skipped for attendanceId={}", attendanceId);
            return "SKIPPED";
        }
        if (reminderId == null) {
            return "SKIPPED";
        }

        // Step 2: Pre-send recheck in a fresh read transaction
        DeliveryPlan plan = txNew.execute(status -> recheckAndBuildPlan(attendanceId));
        if (plan == null || plan.suppressionCode() != null) {
            String code = plan != null ? plan.suppressionCode() : "SUPPRESSED_MISSING_SHIFT";
            txNew.executeWithoutResult(status -> markSuppressed(reminderId, code));
            return "SUPPRESSED";
        }

        // Step 3: Deliver outside DB transaction
        SendResult result = sender.sendMissedCheckoutReminder(
            plan.telegramChatId(), plan.messageText(), plan.miniAppUrl());

        // Step 4: Persist delivery outcome durably
        txNew.executeWithoutResult(status -> recordOutcome(reminderId, result));

        return switch (result.outcome()) {
            case SENT -> "SENT";
            case CONFIRMED_FAILURE -> "FAILED";
            case DELIVERY_UNKNOWN -> "DELIVERY_UNKNOWN";
        };
    }

    private Long tryClaimShift(Long attendanceId, String workerId) {
        Instant now = clock.instant();
        Attendance shift = attendanceRepo.findById(attendanceId).orElse(null);
        if (shift == null || shift.getClockOutTime() != null || !shift.isOverdueAt(now)) {
            return null;
        }
        Optional<MissedCheckoutReminder> existingOpt = reminderRepo.findByAttendanceIdForUpdate(attendanceId);
        if (existingOpt.isEmpty()) {
            Long siteId = shift.getCheckInWorksiteId() != null
                ? shift.getCheckInWorksiteId()
                : (shift.getUser().getWorksite() != null ? shift.getUser().getWorksite().getId() : null);
            MissedCheckoutReminder created = MissedCheckoutReminder.builder()
                .attendanceId(attendanceId)
                .userId(shift.getUser().getId())
                .worksiteId(siteId)
                .scheduleId(shift.getScheduleId())
                .workday(shift.getDate())
                .status(DeliveryStatus.CLAIMED)
                .attemptCount(1)
                .claimedBy(workerId)
                .claimedAt(now)
                .lastAttemptAt(now)
                .build();
            return reminderRepo.saveAndFlush(created).getId();
        }

        MissedCheckoutReminder existing = existingOpt.get();
        // Never re-claim SENT, DELIVERY_UNKNOWN, SUPPRESSED, or active CLAIMED rows
        if (existing.getStatus() != DeliveryStatus.FAILED) {
            return null;
        }
        if (existing.getAttemptCount() >= MAX_ATTEMPTS
                || existing.getNextRetryAt() == null
                || now.isBefore(existing.getNextRetryAt())) {
            return null;
        }
        existing.setStatus(DeliveryStatus.CLAIMED);
        existing.setAttemptCount(existing.getAttemptCount() + 1);
        existing.setClaimedBy(workerId);
        existing.setClaimedAt(now);
        existing.setLastAttemptAt(now);
        return reminderRepo.saveAndFlush(existing).getId();
    }

    private record DeliveryPlan(Long telegramChatId, String messageText, String miniAppUrl, String suppressionCode) {}

    private DeliveryPlan recheckAndBuildPlan(Long attendanceId) {
        Instant now = clock.instant();
        Attendance shift = attendanceRepo.findById(attendanceId).orElse(null);
        if (shift == null || shift.getClockOutTime() != null) {
            return new DeliveryPlan(null, null, null, "SUPPRESSED_CHECKED_OUT");
        }
        if (!shift.isOverdueAt(now)) {
            return new DeliveryPlan(null, null, null, "SUPPRESSED_NOT_OVERDUE");
        }
        User user = userRepo.findById(shift.getUser().getId()).orElse(null);
        if (user == null || !Boolean.TRUE.equals(user.getActive())) {
            return new DeliveryPlan(null, null, null, "SUPPRESSED_USER_INACTIVE");
        }
        if (Boolean.FALSE.equals(user.getTelegramRemindersEnabled())) {
            return new DeliveryPlan(null, null, null, "SUPPRESSED_PREFERENCE_DISABLED");
        }
        if (!Boolean.TRUE.equals(user.getTelegramRemindersEnabled()) || user.getTelegramRemindersConsentAt() == null) {
            return new DeliveryPlan(null, null, null, "SUPPRESSED_PREFERENCE_UNSET");
        }
        Long siteId = shift.getCheckInWorksiteId() != null
            ? shift.getCheckInWorksiteId()
            : (user.getWorksite() != null ? user.getWorksite().getId() : null);
        Worksite site = siteId != null ? worksiteRepo.findById(siteId).orElse(null) : null;
        if (site == null || !Boolean.TRUE.equals(site.getActive())) {
            return new DeliveryPlan(null, null, null, "SUPPRESSED_SITE_INACTIVE");
        }
        TelegramAccountLink link = linkRepo.findByUserIdAndActiveTrue(user.getId()).orElse(null);
        if (link == null || link.getTelegramUserId() == null) {
            return new DeliveryPlan(null, null, null, "SUPPRESSED_UNLINKED");
        }

        ZoneId zone = resolveZone(shift.getWorksiteTimezone(), site);
        String checkInStr = shift.getClockInTime() != null ? TIME_FMT.format(shift.getClockInTime()) : "—";
        String schedEndStr = shift.getScheduledEndAt() != null
            ? TIME_FMT.format(ZonedDateTime.ofInstant(shift.getScheduledEndAt(), zone))
            : "—";
        String siteName = StringUtils.hasText(shift.getCheckInWorksiteName())
            ? shift.getCheckInWorksiteName()
            : site.getName();

        // Non-sensitive message: identifies shift + status action; excludes coordinates & personal details.
        String text = "Missed checkout reminder\n"
            + "Workday: " + shift.getDate() + "\n"
            + "Worksite: " + siteName + "\n"
            + "Checked in: " + checkInStr + " (" + zone.getId() + ")\n"
            + "Scheduled end: " + schedEndStr + "\n"
            + "Use /status to view your attendance receipt or /checkout when ready.";

        String miniAppUrl = telegramProperties.getMiniAppUrl();
        return new DeliveryPlan(link.getTelegramUserId(), text, miniAppUrl, null);
    }

    private void markSuppressed(Long reminderId, String code) {
        reminderRepo.findById(reminderId).ifPresent(r -> {
            r.setStatus(DeliveryStatus.SUPPRESSED);
            r.setLastOutcomeCode(code);
            r.setNextRetryAt(null);
            reminderRepo.saveAndFlush(r);
        });
    }

    private void recordOutcome(Long reminderId, SendResult result) {
        Instant now = clock.instant();
        reminderRepo.findById(reminderId).ifPresent(r -> {
            r.setLastAttemptAt(now);
            String detail = sanitize(result.sanitizedDetail());
            if (result.outcome() == Outcome.SENT) {
                r.setStatus(DeliveryStatus.SENT);
                r.setSentAt(now);
                r.setTelegramMessageId(result.messageId());
                r.setLastOutcomeCode("HTTP_" + (result.httpStatus() != null ? result.httpStatus() : 200));
                r.setLastErrorSummary(null);
                r.setNextRetryAt(null);
            } else if (result.outcome() == Outcome.DELIVERY_UNKNOWN) {
                // Do NOT auto-resend when Telegram may have accepted the message but the response was lost.
                r.setStatus(DeliveryStatus.DELIVERY_UNKNOWN);
                r.setLastOutcomeCode("DELIVERY_UNKNOWN");
                r.setLastErrorSummary(detail);
                r.setNextRetryAt(null);
            } else {
                r.setStatus(DeliveryStatus.FAILED);
                r.setLastOutcomeCode(result.httpStatus() != null ? "HTTP_" + result.httpStatus() : "CONFIRMED_FAILURE");
                r.setLastErrorSummary(detail);
                boolean permanent = result.httpStatus() != null
                    && (result.httpStatus() == 400 || result.httpStatus() == 403 || result.httpStatus() == 404);
                if (permanent || r.getAttemptCount() >= MAX_ATTEMPTS) {
                    r.setNextRetryAt(null);
                } else {
                    r.setNextRetryAt(now.plusSeconds(RETRY_BACKOFF_SECONDS));
                }
            }
            reminderRepo.saveAndFlush(r);
        });
    }

    private ZoneId resolveZone(String tz, Worksite site) {
        if (StringUtils.hasText(tz)) {
            try { return ZoneId.of(tz.trim()); } catch (Exception ignored) {}
        }
        return site != null ? site.resolvedZoneId() : ZoneId.of(AppAttendanceProperties.DEFAULT_TIMEZONE);
    }

    private String sanitize(String detail) {
        if (!StringUtils.hasText(detail)) return null;
        String clean = detail.replaceAll("bot[0-9]+:[A-Za-z0-9_-]+", "bot[REDACTED]");
        return clean.length() > 255 ? clean.substring(0, 255) : clean;
    }
}
