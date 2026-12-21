package com.hrms.dto;

import com.hrms.entity.Attendance;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AttendanceResponse {
    private Long id;
    private UserSummaryResponse user;
    private LocalDate date;
    private Instant lunchOut;
    private Instant returnAt;
    private Instant lunchDue;
    private boolean awaitingReturn;
    private boolean missingReturn;
    private LocalDateTime clockInTime;
    private LocalDateTime clockOutTime;
    private Attendance.AttendanceStatus status;
    private Double hoursWorked;
    private Double overtimeHours;
    private Integer lateMinutes;
    private String clockInNote;
    private String clockOutNote;
    private Long checkInWorksiteId;
    private String checkInWorksiteName;
    private Double checkInDistanceMeters;
    private Long checkOutWorksiteId;
    private String checkOutWorksiteName;
    private Double checkOutDistanceMeters;
    private String source;
    private Long scheduleId;
    private Instant scheduledStartAt;
    private Instant scheduledEndAt;
    private Integer graceMinutes;
    private String worksiteTimezone;
    private Boolean overdue;
    private String correctionStatus;

    public static AttendanceResponse from(Attendance a) {
        return from(a, Instant.now(), null);
    }

    public static AttendanceResponse from(Attendance a, Instant now, String correctionStatus) {
        if (a == null) {
            return null;
        }
        return AttendanceResponse.builder()
            .id(a.getId())
            .user(UserSummaryResponse.from(a.getUser()))
            .date(a.getDate())
            .lunchOut(a.getLunchOut()).returnAt(a.getReturnAt()).lunchDue(a.getLunchDue())
            .awaitingReturn(a.awaitingReturn()).missingReturn(a.missingReturn(now))
            .clockInTime(a.getClockInTime())
            .clockOutTime(a.getClockOutTime())
            .status(a.getStatus())
            .hoursWorked(a.getHoursWorked())
            .overtimeHours(a.getOvertimeHours())
            .lateMinutes(a.getLateMinutes())
            .clockInNote(a.getClockInNote())
            .clockOutNote(a.getClockOutNote())
            .checkInWorksiteId(a.getCheckInWorksiteId())
            .checkInWorksiteName(a.getCheckInWorksiteName())
            .checkInDistanceMeters(a.getCheckInDistanceMeters())
            .checkOutWorksiteId(a.getCheckOutWorksiteId())
            .checkOutWorksiteName(a.getCheckOutWorksiteName())
            .checkOutDistanceMeters(a.getCheckOutDistanceMeters())
            .source(a.getSource())
            .scheduleId(a.getScheduleId())
            .scheduledStartAt(a.getScheduledStartAt())
            .scheduledEndAt(a.getScheduledEndAt())
            .graceMinutes(a.getGraceMinutes())
            .worksiteTimezone(a.getWorksiteTimezone())
            .overdue(a.isOverdueAt(now))
            .correctionStatus(correctionStatus)
            .build();
    }
}
