package com.hrms.service;

import com.hrms.entity.*;
import com.hrms.entity.ShiftPromptDelivery.PromptType;
import com.hrms.repository.*;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Automatically sends Telegram check-in and check-out prompts with menu buttons
 * 15 minutes before each opted-in staff member's scheduled shift start and end,
 * strictly on their configured working days (skipping rest days and public holidays).
 */
@Service
@RequiredArgsConstructor
public class ShiftPromptReminderService {

    private static final Logger log = LoggerFactory.getLogger(ShiftPromptReminderService.class);
    private static final long LEAD_MINUTES = 15;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm");

    private final TelegramAccountLinkRepository linkRepo;
    private final ShiftTemplateRepository templateRepo;
    private final WorkScheduleRepository scheduleRepo;
    private final AttendanceRepository attendanceRepo;
    private final ShiftPromptDeliveryRepository deliveryRepo;
    private final TelegramBotApiClient botApiClient;
    private final Clock clock;

    @Value("${app.attendance.reminders.enabled:false}")
    private boolean schedulerEnabled;

    public record ShiftWindow(LocalDate workday, Instant startAt, Instant endAt, LocalTime startLocal, LocalTime endLocal) {}
    public record PromptSummary(int inspected, int checkInSent, int checkOutSent) {}

    @Scheduled(fixedDelayString = "${app.attendance.reminders.poll-ms:60000}")
    public void scheduledPoll() {
        if (!schedulerEnabled) return;
        processDuePrompts();
    }

    public PromptSummary processDuePrompts() {
        Instant now = clock.instant();
        List<TelegramAccountLink> activeLinks = linkRepo.findAll().stream()
            .filter(l -> Boolean.TRUE.equals(l.getActive()) && l.getTelegramUserId() != null)
            .toList();

        int inspected = 0;
        int checkInSent = 0;
        int checkOutSent = 0;

        for (TelegramAccountLink link : activeLinks) {
            User user = link.getUser();
            if (user == null || !Boolean.TRUE.equals(user.getActive())
                    || !SiteAccess.onlyRole(user, Role.RoleName.ROLE_EMPLOYEE)
                    || user.getWorksite() == null || !Boolean.TRUE.equals(user.getWorksite().getActive())) {
                continue;
            }
            // Respect explicit D6 reminder consent
            if (!Boolean.TRUE.equals(user.getTelegramRemindersEnabled())
                    || user.getTelegramRemindersConsentAt() == null) {
                continue;
            }
            inspected++;

            Worksite site = user.getWorksite();
            ZoneId zone = site.resolvedZoneId();
            LocalDate localToday = ZonedDateTime.ofInstant(now, zone).toLocalDate();
            ShiftWindow window = resolveWorkingShift(user, site, localToday, zone);
            if (window == null) {
                continue; // Not a working day or no schedule configured
            }

            // 1) 15-minute pre-check-in prompt (only if not yet checked in today)
            Instant checkInPromptAt = window.startAt().minusSeconds(LEAD_MINUTES * 60);
            if (!now.isBefore(checkInPromptAt) && !now.isAfter(window.startAt())) {
                boolean alreadyIn = attendanceRepo.findByUserIdAndDate(user.getId(), window.workday())
                    .map(a -> a.getClockInTime() != null)
                    .orElse(false);
                if (!alreadyIn && claimOnce(user.getId(), window.workday(), PromptType.CHECK_IN, now)) {
                    String msg = "⏰ Upcoming shift — Check-in at " + TIME_FMT.format(window.startLocal())
                        + "\n🏢 Worksite: " + site.getName()
                        + "\n🕐 Today's shift: " + TIME_FMT.format(window.startLocal())
                        + (window.endLocal() != null ? " – " + TIME_FMT.format(window.endLocal()) : "")
                        + "\n\nTap 🟢 Check in below when you arrive.";
                    botApiClient.sendPrivateReply(
                        link.getTelegramUserId(),
                        new TelegramChatService.Reply(msg, TelegramChatService.Keyboard.MENU));
                    checkInSent++;
                }
            }

            // 2) 15-minute pre-check-out prompt (only if currently checked in and not checked out)
            if (window.endAt() != null && window.endLocal() != null) {
                Instant checkOutPromptAt = window.endAt().minusSeconds(LEAD_MINUTES * 60);
                if (!now.isBefore(checkOutPromptAt) && !now.isAfter(window.endAt())) {
                    boolean isOpen = attendanceRepo.findByUserIdAndDate(user.getId(), window.workday())
                        .map(a -> a.getClockInTime() != null && a.getClockOutTime() == null)
                        .orElse(false);
                    if (isOpen && claimOnce(user.getId(), window.workday(), PromptType.CHECK_OUT, now)) {
                        String msg = "⏰ Shift ending soon — Check-out at " + TIME_FMT.format(window.endLocal())
                            + "\n🏢 Worksite: " + site.getName()
                            + "\n\nTap 🔴 Check out below when you finish.";
                        botApiClient.sendPrivateReply(
                            link.getTelegramUserId(),
                            new TelegramChatService.Reply(msg, TelegramChatService.Keyboard.MENU));
                        checkOutSent++;
                    }
                }
            }
        }
        return new PromptSummary(inspected, checkInSent, checkOutSent);
    }

    ShiftWindow resolveWorkingShift(User user, Worksite site, LocalDate day, ZoneId zone) {
        // 1. Dated schedule takes precedence
        List<WorkSchedule> dated = scheduleRepo.findByUserIdAndActiveTrueOrderByStartDateDescStartTimeAsc(user.getId());
        for (WorkSchedule ws : dated) {
            if (ws.getWorksite() != null && ws.getWorksite().getId().equals(site.getId())
                    && day.equals(ws.getStartDate())) {
                return new ShiftWindow(day, ws.getScheduledStartAt(), ws.getScheduledEndAt(),
                    ws.getStartTime(), ws.getEndTime());
            }
        }

        // 2. Recurring shift template (respects working weekdays and public holidays!)
        if (user.getShiftTemplateId() != null) {
            ShiftTemplate tpl = templateRepo.findByIdAndSiteId(user.getShiftTemplateId(), site.getId()).orElse(null);
            if (tpl != null) {
                if (!tpl.working(day)) {
                    return null; // Rest day or public holiday
                }
                LocalTime start = user.getWorkStartTime() != null ? user.getWorkStartTime() : tpl.getStartTime();
                LocalTime end = user.getWorkEndTime() != null ? user.getWorkEndTime() : tpl.getEndTime();
                if (start == null) return null;
                Instant startAt = day.atTime(start).atZone(zone).toInstant();
                Instant endAt = end == null ? null
                    : (end.isBefore(start) ? day.plusDays(1) : day).atTime(end).atZone(zone).toInstant();
                return new ShiftWindow(day, startAt, endAt, start, end);
            }
        }

        // 3. Individual custom workStartTime / workEndTime without a template (Mon–Fri default)
        if (user.getWorkStartTime() != null) {
            DayOfWeek dow = day.getDayOfWeek();
            if (dow == DayOfWeek.SATURDAY || dow == DayOfWeek.SUNDAY) {
                return null;
            }
            LocalTime start = user.getWorkStartTime();
            LocalTime end = user.getWorkEndTime();
            Instant startAt = day.atTime(start).atZone(zone).toInstant();
            Instant endAt = end == null ? null
                : (end.isBefore(start) ? day.plusDays(1) : day).atTime(end).atZone(zone).toInstant();
            return new ShiftWindow(day, startAt, endAt, start, end);
        }
        return null;
    }

    private boolean claimOnce(Long userId, LocalDate workday, PromptType type, Instant now) {
        if (deliveryRepo.existsByUserIdAndWorkdayAndPromptType(userId, workday, type)) {
            return false;
        }
        try {
            deliveryRepo.saveAndFlush(ShiftPromptDelivery.builder()
                .userId(userId)
                .workday(workday)
                .promptType(type)
                .sentAt(now)
                .build());
            return true;
        } catch (DataIntegrityViolationException dup) {
            log.debug("[ShiftPrompt] Duplicate prompt suppressed userId={} day={} type={}", userId, workday, type);
            return false;
        }
    }
}
