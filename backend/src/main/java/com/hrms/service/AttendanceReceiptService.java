package com.hrms.service;

import com.hrms.config.AppAttendanceProperties;
import com.hrms.dto.AttendanceReceiptResponse;
import com.hrms.entity.Attendance;
import com.hrms.entity.User;
import com.hrms.entity.Worksite;
import com.hrms.repository.AttendanceRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Builds read-only attendance receipts for Web and Telegram clients without
 * mutating attendance state or requiring a location reading.
 */
@Service
@RequiredArgsConstructor
public class AttendanceReceiptService {

    private final AttendanceRepository attendanceRepo;
    private final Clock clock;

    public AttendanceReceiptResponse getReceipt(User user) {
        Worksite assigned = user.getWorksite();
        boolean worksiteAssigned = assigned != null && Boolean.TRUE.equals(assigned.getActive());
        String assignedName = assigned != null ? assigned.getName() : null;
        String defaultTz = assigned != null ? assigned.resolvedZoneId().getId() : AppAttendanceProperties.DEFAULT_TIMEZONE;

        // Always prefer an active open shift (supports reopening after midnight for overnight shifts)
        Optional<Attendance> openOpt = attendanceRepo
            .findFirstByUserIdAndClockInTimeIsNotNullAndClockOutTimeIsNullOrderByClockInTimeDesc(user.getId());
        Attendance latest = openOpt.orElseGet(() -> {
            List<Attendance> recent = attendanceRepo.latestPunch(user.getId(), PageRequest.of(0, 1));
            return recent.isEmpty() ? null : recent.get(0);
        });

        if (latest == null) {
            String emptyMsg = worksiteAssigned
                ? "No attendance recorded yet. Check in when you arrive at " + assignedName + "."
                : "No attendance recorded yet. Ask your Super Admin to assign an active worksite.";
            return AttendanceReceiptResponse.builder()
                .state("NO_HISTORY")
                .latestAction("NONE")
                .worksiteTimezone(defaultTz)
                .openShift(false)
                .overdue(false)
                .worksiteAssigned(worksiteAssigned)
                .assignedWorksiteName(assignedName)
                .message(emptyMsg)
                .build();
        }

        Instant now = clock.instant();
        String tz = StringUtils.hasText(latest.getWorksiteTimezone()) ? latest.getWorksiteTimezone() : defaultTz;
        boolean checkedOut = latest.getClockOutTime() != null;
        String recordedWorksite = checkedOut
            ? firstNonBlank(latest.getCheckOutWorksiteName(), latest.getCheckInWorksiteName(), assignedName)
            : firstNonBlank(latest.getCheckInWorksiteName(), assignedName);

        boolean overdue = latest.isOverdueAt(now);
        String msg = checkedOut
            ? "Checked out for workday " + latest.getDate() + (recordedWorksite != null ? " at " + recordedWorksite : "") + "."
            : (overdue
                ? "Open shift for workday " + latest.getDate() + " is past its scheduled checkout cutoff."
                : "Currently checked in for workday " + latest.getDate() + (recordedWorksite != null ? " at " + recordedWorksite : "") + ".");

        return AttendanceReceiptResponse.builder()
            .state(checkedOut ? "CHECKED_OUT" : "CHECKED_IN")
            .latestAction(checkedOut ? "CLOCK_OUT" : "CLOCK_IN")
            .attendanceId(latest.getId())
            .workday(latest.getDate())
            .lunchOut(latest.getLunchOut()).returnAt(latest.getReturnAt()).lunchDue(latest.getLunchDue())
            .awaitingReturn(latest.awaitingReturn()).missingReturn(latest.missingReturn(now))
            .recordedAt(checkedOut ? latest.getClockOutTime() : latest.getReturnAt() == null
                ? latest.getClockInTime() : java.time.LocalDateTime.ofInstant(latest.getReturnAt(), java.time.ZoneId.of(tz)))
            .recordedAtInstant(checkedOut ? latest.getClockOutAt() : latest.getReturnAt() != null ? latest.getReturnAt() : latest.getClockInAt())
            .worksite(recordedWorksite)
            .worksiteTimezone(tz)
            .clockInTime(latest.getClockInTime())
            .clockOutTime(latest.getClockOutTime())
            .source(latest.getSource())
            .openShift(!checkedOut)
            .scheduledEndAt(latest.getScheduledEndAt())
            .overdue(overdue)
            .worksiteAssigned(worksiteAssigned)
            .assignedWorksiteName(assignedName)
            .message(latest.awaitingReturn() ? "Lunch checkout saved. Check in again when you return." : msg)
            .build();
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (StringUtils.hasText(v)) return v;
        }
        return null;
    }
}
