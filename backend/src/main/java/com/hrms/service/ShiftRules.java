package com.hrms.service;

import com.hrms.entity.*;
import com.hrms.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.time.*;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class ShiftRules {
    private final ShiftTemplateRepository templates;
    private final OvertimeRequestRepository requests;
    private final Clock clock;

    public ShiftTemplate template(User user, Worksite site) {
        if (user.getShiftTemplateId() == null) return null;
        return templates.findByIdAndSiteId(user.getShiftTemplateId(), site.getId())
            .orElseThrow(() -> new IllegalStateException("Ask HR to assign a schedule for this site"));
    }

    public LocalDate workday(User user, LocalDateTime now, ShiftTemplate template) {
        if (template != null && user.getWorkEndTime().isBefore(user.getWorkStartTime())
                && now.toLocalTime().isBefore(user.getWorkEndTime())) return now.toLocalDate().minusDays(1);
        return now.toLocalDate();
    }

    private Instant instant(LocalDate date, LocalTime time, ZoneId zone) {
        LocalDateTime local = date.atTime(time);
        if (zone.getRules().getValidOffsets(local).size() != 1)
            throw new IllegalArgumentException("Ambiguous or missing local schedule time");
        return local.atZone(zone).toInstant();
    }

    public void snapshot(Attendance row, ShiftTemplate t, ZoneId zone) {
        User user = row.getUser();
        LocalDate date = row.getDate();
        if (row.getScheduleId() == null && t != null) {
            LocalTime start = user.getWorkStartTime(), end = user.getWorkEndTime();
            t.validate(start, end);
            row.setScheduledStartAt(instant(date, start, zone));
            row.setScheduledEndAt(instant(end.isBefore(start) ? date.plusDays(1) : date, end, zone));
            row.setDayOff(!t.working(date));
            row.setGraceMinutes(t.getCheckoutGrace());
            row.setCutoffInclusive(t.isCutoffInclusive());
            LocalTime lunchEnd = user.getLunchEnd() != null ? user.getLunchEnd() : t.getLunchEnd();
            if (lunchEnd != null && t.working(date))
                row.setLunchDue(instant(date, lunchEnd, zone));
        }
        if (row.getScheduledStartAt() == null) return;
        row.setLateGrace(t == null ? 15 : t.getLateGrace());
        row.setOtRate(t == null ? new BigDecimal("1.50") : t.rate(date));
        lateness(row);
    }

    public void lateness(Attendance row) {
        if (row.getLateGrace() == null) return;
        Instant threshold = row.getScheduledStartAt().plusSeconds(row.getLateGrace() * 60L);
        boolean late = !Boolean.TRUE.equals(row.getDayOff()) && row.getClockInAt().isAfter(threshold);
        int minutes = late ? Math.max(1, (int)Duration.between(threshold, row.getClockInAt()).toMinutes()) : 0;
        if (row.getLunchDue() != null && row.getReturnAt() != null) {
            Instant due = row.getLunchDue().plusSeconds(row.getLateGrace() * 60L);
            if (row.getReturnAt().isAfter(due))
                minutes += Math.max(1, (int)Duration.between(due, row.getReturnAt()).toMinutes());
        }
        row.setLateMinutes(minutes);
        row.setStatus(minutes > 0 ? Attendance.AttendanceStatus.LATE : Attendance.AttendanceStatus.PRESENT);
    }

    public void detect(Attendance row) {
        if (row.getScheduledEndAt() == null || row.awaitingReturn()) return;
        Instant start = row.getReturnAt() == null ? row.getClockInAt() : row.getReturnAt();
        if (start == null || row.getClockOutAt() == null) return;
        if (!Boolean.TRUE.equals(row.getDayOff()) && start.isBefore(row.getScheduledEndAt()))
            start = row.getScheduledEndAt();
        int minutes = Math.max(0, (int)Duration.between(start, row.getClockOutAt()).toMinutes());
        row.setOvertimeHours(Math.round(minutes / 60.0 * 100) / 100.0);
        User employee = row.getUser();
        var old = requests.findFirstByEmployeeIdAndWorkdayOrderByRevisionNumberDescIdDesc(employee.getId(), row.getDate()).orElse(null);
        if (minutes == 0 && (old == null || old.getAttendanceId() == null)) return;
        if (old != null && !Objects.equals(old.getWorksiteId(), row.getCheckInWorksiteId()))
            throw new IllegalStateException("Overtime belongs to another site");
        if (old != null && old.getStatus() != OvertimeRequest.Status.PENDING) {
            if (old.getMinutes() != minutes) throw new IllegalStateException("Review the previous overtime decision before correcting hours");
            return;
        }
        var request = old == null ? new OvertimeRequest() : old;
        request.setEmployee(employee);
        request.setWorksiteId(row.getCheckInWorksiteId());
        request.setWorkday(row.getDate());
        request.setAttendanceId(row.getId());
        request.setMinutes(minutes);
        request.setMultiplier(row.getOtRate() == null ? new BigDecimal("1.50") : row.getOtRate());
        request.setReason(Boolean.TRUE.equals(row.getDayOff()) ? "Work on a scheduled day off" : "Worked beyond scheduled checkout");
        request.setSubmittedAt(clock.instant());
        if (minutes == 0) {
            request.setStatus(OvertimeRequest.Status.REJECTED);
            request.setDecisionNote("Correction removed overtime");
            request.setReviewedAt(clock.instant());
        }
        requests.save(request);
    }
}
