package com.hrms.dto;

import com.hrms.entity.WorkSchedule;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WorkScheduleResponse {
    private Long id;
    private Long userId;
    private String employeeId;
    private String employeeName;
    private Long worksiteId;
    private String worksiteName;
    private LocalDate startDate;
    private LocalTime startTime;
    private LocalDate endDate;
    private LocalTime endTime;
    private String timezone;
    private Instant scheduledStartAt;
    private Instant scheduledEndAt;
    private Integer graceMinutes;
    private Boolean cutoffInclusive;
    private Boolean overnight;
    private Boolean active;
    private Long createdBy;
    private Instant createdAt;
    private Instant updatedAt;

    public static WorkScheduleResponse from(WorkSchedule s) {
        if (s == null) return null;
        return WorkScheduleResponse.builder()
            .id(s.getId())
            .userId(s.getUser().getId())
            .employeeId(s.getUser().getEmployeeId())
            .employeeName(s.getUser().getFirstName() + " " + s.getUser().getLastName())
            .worksiteId(s.getWorksite().getId())
            .worksiteName(s.getWorksite().getName())
            .startDate(s.getStartDate())
            .startTime(s.getStartTime())
            .endDate(s.getEndDate())
            .endTime(s.getEndTime())
            .timezone(s.getTimezone())
            .scheduledStartAt(s.getScheduledStartAt())
            .scheduledEndAt(s.getScheduledEndAt())
            .graceMinutes(s.getGraceMinutes())
            .cutoffInclusive(Boolean.TRUE.equals(s.getCutoffInclusive()))
            .overnight(s.isOvernight())
            .active(s.getActive())
            .createdBy(s.getCreatedBy())
            .createdAt(s.getCreatedAt())
            .updatedAt(s.getUpdatedAt())
            .build();
    }
}
