package com.hrms.dto;

import com.hrms.entity.Attendance;
import lombok.*;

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

    public static AttendanceResponse from(Attendance a) {
        if (a == null) {
            return null;
        }
        return AttendanceResponse.builder()
            .id(a.getId())
            .user(UserSummaryResponse.from(a.getUser()))
            .date(a.getDate())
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
            .build();
    }
}
