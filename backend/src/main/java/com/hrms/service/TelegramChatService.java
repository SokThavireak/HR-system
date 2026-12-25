package com.hrms.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.hrms.dto.LocationAttendanceRequest;
import com.hrms.entity.Attendance;
import com.hrms.entity.TelegramAccountLink;
import com.hrms.entity.User;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.TelegramAccountLinkRepository;
import com.hrms.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

import static com.hrms.config.AppAttendanceProperties.MAX_AGE_SECONDS;
import static com.hrms.service.TelegramChatService.Keyboard.*;

@Service
@RequiredArgsConstructor
public class TelegramChatService {
    public enum Keyboard { LOGIN, MENU, LIVE, LOCATION, REMOVE }
    public record Reply(String text, Keyboard keyboard) {}

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String SHARE_LIVE =
        "On your phone, tap 📎 or + → Location → Share Live Location. Choose the shortest duration.";
    private static final String STOP_LIVE = "\nTap Stop Sharing on your live map now.";
    private static final String LOGIN_HELP = """
        Tap Sign in below. Enter your work email or employee ID and password in the form.
        After sign-in, return here to check in, check out or view history. Never send your password in chat.""";
    private final TelegramAccountLinkRepository links;
    private final UserRepository users;
    private final AttendanceRepository records;
    private final AttendanceService attendance;
    private final AttendanceReceiptService receiptService;
    private final TelegramService telegram;
    private final com.hrms.repository.ShiftTemplateRepository shiftTemplates;
    private final Clock clock;

    private static String time(LocalDateTime value) {
        return value == null ? "—" : TIME.format(value);
    }

    public static Reply welcome(String name) {
        return new Reply(
            "👋 Welcome, " + name + "!\n\n"
            + "Use the menu buttons below:\n"
            + "• 🟢 Check in / 🔴 Check out — Live GPS attendance\n"
            + "• 📊 Status / 📅 My Schedule — Today's shift & hours\n"
            + "• 📜 History / 📍 Check location — Records & GPS test\n"
            + "• 🔔 Reminders — Turn 15-min pre-shift alerts on or off\n\n"
            + "Commands: /checkin · /checkout · /status · /schedule · /history · /gps · /reminders · /logout",
            MENU);
    }

    // Lock the employee first, then read the current link, just as in link/unlink.
    // The controller sends replies only after this transaction commits.
    @Transactional
    public Reply handle(long sender, JsonNode message, boolean edited) {
        String command = message.path("text").asText("").strip().toLowerCase(Locale.ROOT);
        if (command.startsWith("/")) command = command.replaceFirst("@[a-z0-9_]+(?=\\s|$)", "");
        TelegramAccountLink link = links.owner(sender).flatMap(users::findByIdForUpdate)
            .flatMap(user -> links.findByUserIdAndActiveTrue(user.getId()))
            .filter(l -> l.getTelegramUserId() == sender).orElse(null);
        if (link == null) return edited ? null : new Reply(LOGIN_HELP, LOGIN);
        long messageId = message.path("message_id").asLong();
        long date = message.path("date").asLong();
        if (messageId <= 0 || date < link.getLinkedAt().getEpochSecond()) return null;
        if (edited) {
            // Only a live share awaiting accuracy may update its original Telegram message.
            if (!Long.valueOf(messageId).equals(link.getLastMessageId()) || !waiting(link.getPendingAction())) return null;
            long editDate = message.path("edit_date").asLong();
            if (editDate < date || !fresh(editDate)) return null;
            TelegramService.requireEmployee(link.getUser());
            return locate(link, message, date, editDate, true);
        }
        if (link.getLastMessageId() != null && messageId <= link.getLastMessageId()) return null;
        link.setLastMessageId(messageId);
        User user = link.getUser();
        String stopReminder = waiting(link.getPendingAction()) ? STOP_LIVE : "";
        if (command.equals("/logout") || command.equals("log out") || command.equals("🚪 log out")) {
            telegram.unlinkTelegram(user.getId());
            return new Reply("👋 Logged out of Telegram attendance. Use /login to connect again." + stopReminder, LOGIN);
        }
        TelegramService.requireEmployee(user);
        if (message.has("location")) return locate(link, message, date, date, false);
        link.clearLocationRequest();
        return switch (command) {
            case "/start", "/login", "log in", "/help" -> welcome(user.getFirstName());
            case "/checkin", "check in", "🟢 check in" -> prompt(link, true, date);
            case "/checkout", "check out", "🔴 check out" -> prompt(link, false, date);
            case "/status", "status", "attendance status", "📊 status" -> statusReceipt(user);
            case "/schedule", "my schedule", "📅 my schedule" -> mySchedule(user);
            case "/reminders", "reminders", "🔔 reminders" -> toggleReminders(user);
            case "/cancel", "cancel" -> new Reply("Location request cancelled." + stopReminder, MENU);
            case "/gps", "phone gps", "check location", "📍 check location" -> {
                if (!fresh(date)) yield expired();
                link.setPendingAction("GPS");
                link.setLocationRequestedAt(Instant.ofEpochSecond(date));
                yield new Reply("📍 Tap Send current location within 60 seconds to check your worksite distance. This will not record attendance.", LOCATION);
            }
            default -> command.equals("history") || command.equals("📜 history") || command.matches("/history( [1-9][0-9]{0,5})?")
                ? history(user, command.replace("📜 ", "")) : new Reply("Choose an action from the buttons below or send /start.", MENU);
        };
    }

    private Reply mySchedule(User user) {
        var site = user.getWorksite();
        String siteName = site != null ? site.getName() : "Not assigned";
        var tpl = (user.getShiftTemplateId() != null && site != null)
            ? shiftTemplates.findByIdAndSiteId(user.getShiftTemplateId(), site.getId()).orElse(null)
            : null;
        java.time.LocalTime start = user.getWorkStartTime() != null ? user.getWorkStartTime() : (tpl != null ? tpl.getStartTime() : null);
        java.time.LocalTime end = user.getWorkEndTime() != null ? user.getWorkEndTime() : (tpl != null ? tpl.getEndTime() : null);
        java.time.LocalTime lunchStart = user.getLunchStart() != null ? user.getLunchStart() : (tpl != null ? tpl.getLunchStart() : null);
        java.time.LocalTime lunchEnd = user.getLunchEnd() != null ? user.getLunchEnd() : (tpl != null ? tpl.getLunchEnd() : null);

        StringBuilder sb = new StringBuilder("📅 My Schedule\n");
        sb.append("🏢 Worksite: ").append(siteName);
        if (tpl != null) {
            sb.append("\n📋 Template: ").append(tpl.getName());
            sb.append("\n📆 Work days: ").append(formatWeekdays(tpl.getWeekdays()));
        } else {
            sb.append("\n📆 Work days: Mon · Tue · Wed · Thu · Fri");
        }
        if (start != null && end != null) {
            if (lunchStart != null && lunchEnd != null) {
                sb.append("\n🕐 Session 1: ").append(TIME.format(start)).append(" – ").append(TIME.format(lunchStart));
                sb.append("\n🕐 Session 2: ").append(TIME.format(lunchEnd)).append(" – ").append(TIME.format(end));
            } else {
                sb.append("\n🕐 Shift: ").append(TIME.format(start)).append(" – ").append(TIME.format(end));
            }
        } else {
            sb.append("\n🕐 Shift: Standard hours (ask HR to set your schedule)");
        }
        boolean optedIn = Boolean.TRUE.equals(user.getTelegramRemindersEnabled()) && user.getTelegramRemindersConsentAt() != null;
        sb.append("\n🔔 15-min pre-shift alerts: ").append(optedIn ? "ON" : "OFF (tap 🔔 Reminders to enable)");
        return new Reply(sb.toString(), MENU);
    }

    private Reply toggleReminders(User user) {
        boolean currentlyOn = Boolean.TRUE.equals(user.getTelegramRemindersEnabled())
            && user.getTelegramRemindersConsentAt() != null;
        if (currentlyOn) {
            user.setTelegramRemindersEnabled(false);
            user.setTelegramRemindersConsentAt(clock.instant());
            users.save(user);
            return new Reply("🔕 Shift reminders turned OFF.\nYou will not receive automatic 15-minute check-in/check-out alerts. Tap 🔔 Reminders anytime to turn them back ON.", MENU);
        }
        user.setTelegramRemindersEnabled(true);
        user.setTelegramRemindersConsentAt(clock.instant());
        users.save(user);
        return new Reply("🔔 Shift reminders turned ON!\nOn your working days, I will automatically send you a check-in / check-out prompt 15 minutes before your shift starts and ends.", MENU);
    }

    private static String formatWeekdays(String digits) {
        if (digits == null || digits.isBlank()) return "Mon · Tue · Wed · Thu · Fri";
        String[] names = {"Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"};
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if (digits.contains(String.valueOf(i + 1))) {
                if (!sb.isEmpty()) sb.append(" · ");
                sb.append(names[i]);
            }
        }
        return sb.isEmpty() ? "—" : sb.toString();
    }

    private Reply statusReceipt(User user) {
        var r = receiptService.getReceipt(user);
        if ("NO_HISTORY".equals(r.getState())) {
            return new Reply("Attendance status: No history yet.\n" + r.getMessage(), MENU);
        }
        String label = r.isAwaitingReturn() ? "On lunch break. Use /checkin when you return." : "CHECKED_IN".equals(r.getState()) ? "Checked in (open shift)" : "Checked out";
        String site = r.getWorksite() != null ? r.getWorksite() : "—";
        String when = time(r.getRecordedAt());
        String tz = r.getWorksiteTimezone() != null ? " (" + r.getWorksiteTimezone() + ")" : "";
        StringBuilder sb = new StringBuilder();
        sb.append("Attendance status: ").append(label)
          .append("\nWorkday: ").append(r.getWorkday())
          .append("\nRecorded: ").append(when).append(tz)
          .append("\nWorksite: ").append(site);
        if (r.isOverdue()) {
            sb.append("\nNote: This open shift is past its scheduled checkout cutoff.");
        }
        return new Reply(sb.toString(), MENU);
    }

    private Reply prompt(TelegramAccountLink link, boolean in, long date) {
        User user = link.getUser();
        if (user.getWorksite() == null || !Boolean.TRUE.equals(user.getWorksite().getActive()))
            return new Reply("Ask HR to assign you an active worksite before recording attendance.", MENU);
        Attendance open = attendance.findOpenShift(user.getId()).orElse(null);
        Attendance today = open != null ? open : attendance.findByUserAndDate(user.getId(), attendance.currentDateFor(user));
        if (in && today != null && today.awaitingReturn()) today = null;
        if (today != null && today.getClockOutTime() != null)
            return new Reply("Already checked out today at " + time(today.getClockOutTime()) + ".", MENU);
        if (in && today != null && today.getClockInTime() != null)
            return new Reply("Already checked in at " + time(today.getClockInTime()) + ". Use /checkout.", MENU);
        if (!in && (today == null || today.getClockInTime() == null))
            return new Reply("Check in first with /checkin.", MENU);
        if (!fresh(date)) return expired();
        link.setPendingAction(in ? "IN" : "OUT");
        link.setLocationRequestedAt(clock.instant());
        return new Reply((in ? "Check in" : "Check out") + " at " + user.getWorksite().getName()
            + "\nStart a new live share within 60 seconds. " + SHARE_LIVE
            + "\nStop sharing when confirmed or when the minute ends. /cancel cancels attendance only.", LIVE);
    }

    private boolean fresh(long date) {
        long now = clock.instant().getEpochSecond();
        return date <= now && date >= now - MAX_AGE_SECONDS;
    }

    private Reply expired() {
        return new Reply("No current request. Send /checkin or /checkout and start a new Live Location within 60 seconds.", MENU);
    }

    private boolean waiting(String action) {
        return "LIVE_IN".equals(action) || "LIVE_OUT".equals(action);
    }

    private Reply locate(TelegramAccountLink link, JsonNode message, long date, long captured, boolean edited) {
        Instant requested = link.getLocationRequestedAt();
        String action = link.getPendingAction();
        if (waiting(action)) action = action.substring("LIVE_".length());
        if (requested == null || !fresh(requested.getEpochSecond()) || !fresh(date)
                || date < requested.getEpochSecond() || !("IN".equals(action) || "OUT".equals(action) || "GPS".equals(action))) {
            link.clearLocationRequest();
            if (edited) return new Reply("Live Location request expired. Start again with /checkin or /checkout." + STOP_LIVE, MENU);
            return message.path("location").has("live_period") ? new Reply(expired().text() + STOP_LIVE, MENU) : expired();
        }
        JsonNode point = message.path("location");
        boolean gpsOnly = "GPS".equals(action);
        if (!gpsOnly) {
            JsonNode period = point.path("live_period");
            if (message.has("venue") || !period.isIntegralNumber() || !period.canConvertToInt()
                    || period.asInt() < 60 || date + period.asInt() <= clock.instant().getEpochSecond()) {
                if (edited) {
                    link.clearLocationRequest();
                    return new Reply("Live sharing stopped. No attendance recorded. Start a new request.", MENU);
                }
                link.setPendingAction(action);
                return new Reply("Attendance requires Live Location. A pin or current location cannot be used. "
                    + SHARE_LIVE + " The original 60-second deadline still applies.", LIVE);
            }
        }
        if (message.has("venue") || !point.path("latitude").isNumber() || !point.path("longitude").isNumber()
                || !point.path("horizontal_accuracy").isNumber() || point.path("horizontal_accuracy").asDouble() <= 0) {
            if (gpsOnly) return new Reply("Enable precise GPS and send your current location again within 60 seconds.", LOCATION);
            // Some phones supply accuracy only on the next edited_message. Do not restart the deadline.
            link.setPendingAction("LIVE_" + action);
            if (edited) return null;
            return new Reply("Live Location received. Waiting for GPS accuracy within the original 60 seconds. "
                + "Enable precise location. Stop sharing after confirmation or when the minute ends.", LIVE);
        }
        link.clearLocationRequest();
        LocationAttendanceRequest request = LocationAttendanceRequest.builder()
            .latitude(point.get("latitude").asDouble()).longitude(point.get("longitude").asDouble())
            .accuracyMeters(point.get("horizontal_accuracy").asDouble()).capturedAt(Instant.ofEpochSecond(captured))
            .idempotencyKey("tg:" + link.getId() + ":" + link.getLastMessageId()).build();
        // Reject poor GPS readings before entering a nested transactional method:
        // a rollback there would restore the pending location prompt.
        var worksite = link.getUser().getWorksite();
        if (worksite == null || !Boolean.TRUE.equals(worksite.getActive()))
            return new Reply("Ask HR to assign you an active worksite before recording attendance.", MENU);
        try {
            double distance = AttendanceService.validateLocationAndComputeDistance(request, worksite, clock.instant());
            if ("GPS".equals(action)) return new Reply("Within range of " + worksite.getName() + " · "
                + Math.round(distance) + " m away. No attendance recorded.", MENU);
        } catch (IllegalArgumentException rejected) {
            return new Reply(rejected.getMessage() + (gpsOnly ? "\nTry /gps again." : STOP_LIVE + "\nTry /checkin or /checkout again."), MENU);
        }
        Long userId = link.getUser().getId();
        if ("IN".equals(action)) {
            Attendance row = attendance.clockIn(userId, request, "TELEGRAM");
            return new Reply("Checked in at " + time(row.getReturnAt() == null ? row.getClockInTime() : java.time.LocalDateTime.ofInstant(row.getReturnAt(), java.time.ZoneId.of(row.getWorksiteTimezone()))) + " · " + row.getCheckInWorksiteName() + STOP_LIVE, MENU);
        }
        Attendance row = attendance.clockOut(userId, request, "TELEGRAM");
        if (row.awaitingReturn()) return new Reply("Lunch checkout saved at " + time(row.getClockOutTime())
            + ". Use /checkin when you return." + STOP_LIVE, MENU);
        return new Reply("Checked out at " + time(row.getClockOutTime()) + " · " + row.getCheckOutWorksiteName()
            + "\nHours worked: " + row.getHoursWorked() + STOP_LIVE, MENU);
    }

    private Reply history(User user, String command) {
        int page = command.contains(" ") ? Integer.parseInt(command.split(" ")[1]) : 1;
        var rows = records.findByUserOrderByDateDesc(user, PageRequest.of(page - 1, 10));
        if (rows.isEmpty()) return new Reply(page == 1 ? "No attendance records yet." : "No records on this page. Use /history.", MENU);
        StringBuilder text = new StringBuilder("My attendance · In → Out\n");
        for (Attendance row : rows) {
            text.append(row.getDate()).append("   ").append(time(row.getClockInTime())).append(" → ")
                .append(time(row.getClockOutTime())).append("   ").append(row.getStatus()).append('\n');
        }
        if (rows.hasNext()) text.append("\nOlder records: /history ").append(page + 1);
        return new Reply(text.toString(), MENU);
    }
}
