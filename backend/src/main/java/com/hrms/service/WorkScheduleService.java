package com.hrms.service;

import com.hrms.config.AppAttendanceProperties;
import com.hrms.entity.Attendance;
import com.hrms.entity.User;
import com.hrms.entity.WorkSchedule;
import com.hrms.entity.Worksite;
import com.hrms.repository.AttendanceRepository;
import com.hrms.repository.UserRepository;
import com.hrms.repository.WorkScheduleRepository;
import com.hrms.repository.WorksiteRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.*;
import java.util.List;
import java.util.Objects;

/**
 * Manages dated employee shift schedules (including overnight shifts) in the worksite time zone.
 * Enforces explicit end dates, end > start, no overlapping active schedules, and post-check-in edit rules.
 */
@Service
@RequiredArgsConstructor
public class WorkScheduleService {

    private final WorkScheduleRepository scheduleRepo;
    private final AttendanceRepository attendanceRepo;
    private final UserRepository userRepo;
    private final WorksiteRepository worksiteRepo;
    private final SiteAccess siteAccess;

    public record ScheduleInput(
        Long userId,
        String employeeId,
        Long worksiteId,
        LocalDate startDate,
        LocalTime startTime,
        LocalDate endDate,
        LocalTime endTime,
        Integer graceMinutes,
        Boolean cutoffInclusive
    ) {}

    @Transactional
    public WorkSchedule createSchedule(ScheduleInput input) {
        Worksite scopedSite = siteAccess.hrSite();
        User actor = siteAccess.actor();

        User employee = resolveTargetEmployee(input, scopedSite.getId());
        if (!Boolean.TRUE.equals(employee.getActive())) {
            throw new IllegalArgumentException("Cannot schedule an inactive employee");
        }
        if (input.worksiteId() != null && !Objects.equals(input.worksiteId(), scopedSite.getId())) {
            throw new AccessDeniedException("Schedule worksite must match your authorized worksite");
        }
        Worksite worksite = worksiteRepo.findById(scopedSite.getId())
            .filter(w -> Boolean.TRUE.equals(w.getActive()))
            .orElseThrow(() -> new IllegalArgumentException("Active worksite is required"));

        ValidatedWindow window = validateAndBuildWindow(input, worksite);

        List<WorkSchedule> overlaps = scheduleRepo.findOverlapping(
            employee.getId(), window.startAt(), window.endAt(), null);
        if (!overlaps.isEmpty()) {
            throw new IllegalStateException("Employee already has an overlapping schedule in that time window");
        }

        WorkSchedule schedule = WorkSchedule.builder()
            .user(employee)
            .worksite(worksite)
            .startDate(input.startDate())
            .startTime(input.startTime())
            .endDate(input.endDate())
            .endTime(input.endTime())
            .timezone(window.zone().getId())
            .scheduledStartAt(window.startAt())
            .scheduledEndAt(window.endAt())
            .graceMinutes(window.graceMinutes())
            .cutoffInclusive(Boolean.TRUE.equals(input.cutoffInclusive()))
            .active(true)
            .createdBy(actor.getId())
            .build();
        return scheduleRepo.save(schedule);
    }

    @Transactional
    public WorkSchedule updateSchedule(Long scheduleId, ScheduleInput input) {
        Worksite scopedSite = siteAccess.hrSite();
        WorkSchedule existing = scheduleRepo.findById(scheduleId)
            .orElseThrow(() -> new IllegalArgumentException("Schedule not found"));
        if (!Objects.equals(existing.getWorksite().getId(), scopedSite.getId())) {
            throw new AccessDeniedException("Schedule belongs to another worksite");
        }
        if (!Boolean.TRUE.equals(existing.getActive())) {
            throw new IllegalStateException("Cannot edit an inactive schedule");
        }

        Worksite worksite = existing.getWorksite();
        ValidatedWindow window = validateAndBuildWindow(input, worksite);

        // Enforce post-check-in edit rule:
        // If attendance already exists for this schedule:
        //  - Closed shift: no schedule edits permitted (use audited correction instead).
        //  - Open shift: start date/time and worksite cannot be changed; end time must be after check-in.
        //    Update the open attendance row's scheduledEndAt & graceMinutes so cutoff stays consistent.
        List<Attendance> linkedRows = attendanceRepo.findByScheduleId(existing.getId());
        if (!linkedRows.isEmpty()) {
            Attendance row = linkedRows.get(0);
            if (row.getClockOutTime() != null) {
                throw new IllegalStateException(
                    "Cannot edit a schedule after checkout is completed. Submit an attendance correction instead.");
            }
            if (!Objects.equals(existing.getStartDate(), input.startDate())
                    || !Objects.equals(existing.getStartTime(), input.startTime())) {
                throw new IllegalStateException(
                    "Cannot change shift start date or time after the employee has checked in.");
            }
            if (row.getClockInAt() != null && !window.endAt().isAfter(row.getClockInAt())) {
                throw new IllegalArgumentException("Updated shift end must be after the recorded check-in time.");
            }
            if (input.cutoffInclusive() != null
                    && input.cutoffInclusive() != Boolean.TRUE.equals(existing.getCutoffInclusive())) {
                throw new IllegalStateException("Cannot change the deadline rule after check-in");
            }
            row.setScheduledEndAt(window.endAt());
            row.setGraceMinutes(window.graceMinutes());
            attendanceRepo.save(row);
        }

        List<WorkSchedule> overlaps = scheduleRepo.findOverlapping(
            existing.getUser().getId(), window.startAt(), window.endAt(), existing.getId());
        if (!overlaps.isEmpty()) {
            throw new IllegalStateException("Updated schedule overlaps another active schedule for this employee");
        }

        existing.setStartDate(input.startDate());
        existing.setStartTime(input.startTime());
        existing.setEndDate(input.endDate());
        existing.setEndTime(input.endTime());
        existing.setTimezone(window.zone().getId());
        existing.setScheduledStartAt(window.startAt());
        existing.setScheduledEndAt(window.endAt());
        if (input.cutoffInclusive() != null) existing.setCutoffInclusive(input.cutoffInclusive());
        existing.setGraceMinutes(window.graceMinutes());
        return scheduleRepo.save(existing);
    }

    @Transactional
    public void deactivateSchedule(Long scheduleId) {
        Worksite scopedSite = siteAccess.hrSite();
        WorkSchedule existing = scheduleRepo.findById(scheduleId)
            .orElseThrow(() -> new IllegalArgumentException("Schedule not found"));
        if (!Objects.equals(existing.getWorksite().getId(), scopedSite.getId())) {
            throw new AccessDeniedException("Schedule belongs to another worksite");
        }
        if (!attendanceRepo.findByScheduleId(existing.getId()).isEmpty()) {
            throw new IllegalStateException(
                "Cannot delete a schedule that already has recorded attendance.");
        }
        existing.setActive(false);
        scheduleRepo.save(existing);
    }

    public List<WorkSchedule> listForSite(LocalDate from, LocalDate to) {
        Long siteId = siteAccess.hrSite().getId();
        if (from != null && to != null) {
            return scheduleRepo.findByWorksiteIdAndActiveTrueAndStartDateBetweenOrderByStartDateDescStartTimeAsc(
                siteId, from, to);
        }
        return scheduleRepo.findByWorksiteIdAndActiveTrueOrderByStartDateDescStartTimeAsc(siteId);
    }

    public List<WorkSchedule> listForEmployee(Long userId) {
        return scheduleRepo.findByUserIdAndActiveTrueOrderByStartDateDescStartTimeAsc(userId);
    }

    private User resolveTargetEmployee(ScheduleInput input, Long siteId) {
        User employee = null;
        if (input.userId() != null) {
            employee = userRepo.findById(input.userId())
                .orElseThrow(() -> new IllegalArgumentException("Employee not found"));
        } else if (input.employeeId() != null && !input.employeeId().isBlank()) {
            employee = userRepo.findByEmployeeId(input.employeeId().trim())
                .orElseThrow(() -> new IllegalArgumentException("Employee not found"));
        } else {
            throw new IllegalArgumentException("userId or employeeId is required");
        }
        return SiteAccess.requireEmployee(employee, siteId);
    }

    private record ValidatedWindow(ZoneId zone, Instant startAt, Instant endAt, int graceMinutes) {}

    private ValidatedWindow validateAndBuildWindow(ScheduleInput input, Worksite worksite) {
        if (input == null || input.startDate() == null || input.startTime() == null
                || input.endDate() == null || input.endTime() == null) {
            throw new IllegalArgumentException(
                "Explicit startDate, startTime, endDate, and endTime are required");
        }
        ZoneId zone = worksite.resolvedZoneId();
        ZonedDateTime startZdt = ZonedDateTime.of(input.startDate(), input.startTime(), zone);
        ZonedDateTime endZdt = ZonedDateTime.of(input.endDate(), input.endTime(), zone);
        Instant startAt = startZdt.toInstant();
        Instant endAt = endZdt.toInstant();
        if (!endAt.isAfter(startAt)) {
            throw new IllegalArgumentException("Shift end date and time must be strictly after shift start");
        }
        long durationMinutes = Duration.between(startAt, endAt).toMinutes();
        if (durationMinutes > AppAttendanceProperties.MAX_SHIFT_HOURS * 60L) {
            throw new IllegalArgumentException("Shift duration cannot exceed " + AppAttendanceProperties.MAX_SHIFT_HOURS + " hours");
        }
        int grace = input.graceMinutes() != null ? input.graceMinutes() : AppAttendanceProperties.DEFAULT_GRACE_MINUTES;
        if (grace < 0 || grace > AppAttendanceProperties.MAX_GRACE_MINUTES) {
            throw new IllegalArgumentException("graceMinutes must be between 0 and " + AppAttendanceProperties.MAX_GRACE_MINUTES);
        }
        return new ValidatedWindow(zone, startAt, endAt, grace);
    }
}
