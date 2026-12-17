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
    public enum Keyboard { LOGIN, MENU, LOCATION, PHONE, REMOVE }
    public record Reply(String text, Keyboard keyboard) {}

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final String LOGIN_HELP = """
        Tap Sign in to HR System below. Enter your work email or employee ID and password in the form.
        Never send your password in this chat.
        You can also use a one-time link from My Profile in HR System.""";
    private final TelegramAccountLinkRepository links;
    private final UserRepository users;
    private final AttendanceRepository records;
    private final AttendanceService attendance;
    private final TelegramService telegram;
    private final Clock clock;

    private static String time(LocalDateTime value) {
        return value == null ? "—" : TIME.format(value);
    }

    public static Reply welcome(String name) {
        return new Reply("Welcome, " + name + "!\n/checkin · /checkout · /history\n"
            + "/gps for phone location · /logout to disconnect", MENU);
    }

    // Lock the employee first, then read the current link, just as in link/unlink.
    // The controller sends replies only after this transaction commits.
    @Transactional
    public Reply handle(long sender, JsonNode message) {
        String command = message.path("text").asText("").strip().toLowerCase(Locale.ROOT);
        if (command.startsWith("/")) command = command.replaceFirst("@[a-z0-9_]+(?=\\s|$)", "");
        TelegramAccountLink link = links.owner(sender).flatMap(users::findByIdForUpdate)
            .flatMap(user -> links.findByUserIdAndActiveTrue(user.getId()))
            .filter(l -> l.getTelegramUserId() == sender).orElse(null);
        if (link == null) return new Reply(LOGIN_HELP, LOGIN);
        long messageId = message.path("message_id").asLong();
        long date = message.path("date").asLong();
        if (messageId <= 0 || date < link.getLinkedAt().getEpochSecond()
                || (link.getLastMessageId() != null && messageId <= link.getLastMessageId())) return null;
        link.setLastMessageId(messageId);
        User user = link.getUser();
        if (command.equals("/logout") || command.equals("log out")) {
            telegram.unlinkTelegram(user.getId());
            return new Reply("Logged out of Telegram attendance. Use /login to connect again.", REMOVE);
        }
        TelegramService.requireEmployee(user);
        if (message.has("location")) return locate(link, message, date);
        link.clearLocationRequest();
        return switch (command) {
            case "/start", "/login", "log in", "/help" -> welcome(user.getFirstName());
            case "/checkin", "check in" -> prompt(link, true, date);
            case "/checkout", "check out" -> prompt(link, false, date);
            case "/cancel", "cancel" -> new Reply("Location request cancelled.", MENU);
            case "/gps", "phone gps" -> new Reply(
                "Open Attendance, choose Check In or Check Out and allow location access on your phone.", PHONE);
            default -> command.equals("history") || command.matches("/history( [1-9][0-9]{0,5})?")
                ? history(user, command) : new Reply("Choose an action or send /start.", MENU);
        };
    }

    private Reply prompt(TelegramAccountLink link, boolean in, long date) {
        User user = link.getUser();
        if (user.getWorksite() == null || !Boolean.TRUE.equals(user.getWorksite().getActive()))
            return new Reply("Ask HR to assign you an active worksite before recording attendance.", MENU);
        Attendance today = attendance.findByUserAndDate(user.getId(), LocalDate.now());
        if (today != null && today.getClockOutTime() != null)
            return new Reply("Already checked out today at " + time(today.getClockOutTime()) + ".", MENU);
        if (in && today != null && today.getClockInTime() != null)
            return new Reply("Already checked in at " + time(today.getClockInTime()) + ". Use /checkout.", MENU);
        if (!in && (today == null || today.getClockInTime() == null))
            return new Reply("Check in first with /checkin.", MENU);
        if (!fresh(date)) return expired();
        link.setPendingAction(in ? "IN" : "OUT");
        link.setLocationRequestedAt(Instant.ofEpochSecond(date));
        return new Reply((in ? "Check in" : "Check out") + " at " + user.getWorksite().getName()
            + "\nTap Share location within 60 seconds. Your location will be sent in this chat."
            + "\nOr choose Phone GPS to use the Mini App. Use /cancel to stop.", LOCATION);
    }

    private boolean fresh(long date) {
        long now = clock.instant().getEpochSecond();
        return date <= now && date >= now - MAX_AGE_SECONDS;
    }

    private Reply expired() {
        return new Reply("No current request. Send /checkin or /checkout and share a fresh location within 60 seconds.", MENU);
    }

    private Reply locate(TelegramAccountLink link, JsonNode message, long date) {
        Instant requested = link.getLocationRequestedAt();
        String action = link.getPendingAction();
        link.clearLocationRequest();
        if (requested == null || !fresh(requested.getEpochSecond()) || !fresh(date)
                || date < requested.getEpochSecond() || !("IN".equals(action) || "OUT".equals(action)))
            return expired();
        JsonNode point = message.path("location");
        if (message.has("venue")
                || !point.path("latitude").isNumber() || !point.path("longitude").isNumber()
                || !point.path("horizontal_accuracy").isNumber() || point.path("horizontal_accuracy").asDouble() <= 0)
            return new Reply("Unable to verify this location and its accuracy. Open Attendance below and use phone GPS.", PHONE);
        LocationAttendanceRequest request = LocationAttendanceRequest.builder()
            .latitude(point.get("latitude").asDouble()).longitude(point.get("longitude").asDouble())
            .accuracyMeters(point.get("horizontal_accuracy").asDouble()).capturedAt(Instant.ofEpochSecond(date))
            .idempotencyKey("tg:" + link.getId() + ":" + link.getLastMessageId()).build();
        // Reject poor GPS readings before entering a nested transactional method:
        // a rollback there would restore the pending location prompt.
        var worksite = link.getUser().getWorksite();
        if (worksite == null || !Boolean.TRUE.equals(worksite.getActive()))
            return new Reply("Ask HR to assign you an active worksite before recording attendance.", MENU);
        try {
            AttendanceService.validateLocationAndComputeDistance(request, worksite, clock.instant());
        } catch (IllegalArgumentException rejected) {
            return new Reply(rejected.getMessage() + "\nStart a new request with /checkin or /checkout.", MENU);
        }
        Long userId = link.getUser().getId();
        if ("IN".equals(action)) {
            Attendance row = attendance.clockIn(userId, request, "TELEGRAM");
            return new Reply("Checked in at " + time(row.getClockInTime()) + " · " + row.getCheckInWorksiteName(), MENU);
        }
        Attendance row = attendance.clockOut(userId, request, "TELEGRAM");
        return new Reply("Checked out at " + time(row.getClockOutTime()) + " · " + row.getCheckOutWorksiteName()
            + "\nHours worked: " + row.getHoursWorked(), MENU);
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
