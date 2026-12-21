package com.hrms.dto;

import com.hrms.entity.AttendanceCorrection;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AttendanceCorrectionResponse {
    private Long id;
    private Long userId;
    private String employeeId;
    private Long siteId;
    private LocalDate workday;
    private Long requesterId;
    private String requesterRole;
    private Instant requestedAt;
    private Long hrReviewerId;
    private Instant hrReviewedAt;
    private String hrReviewNote;
    private Long deciderId;
    private Instant decidedAt;
    private String decisionNote;
    private String reason;
    private String status;
    private String stageLabel;
    private Long originalId;
    private LocalDateTime beforeIn;
    private LocalDateTime beforeOut;
    private LocalDateTime afterIn;
    private LocalDateTime afterOut;
    private LocalDateTime returnTime;

    public static AttendanceCorrectionResponse from(AttendanceCorrection c) {
        if (c == null) return null;
        return AttendanceCorrectionResponse.builder()
            .id(c.getId())
            .userId(c.getUserId())
            .employeeId(c.getEmployeeId())
            .siteId(c.getSiteId())
            .workday(c.getWorkday() != null ? c.getWorkday() : (c.getAfterIn() != null ? c.getAfterIn().toLocalDate() : null))
            .requesterId(c.getRequesterId())
            .requesterRole(c.getRequesterRole())
            .requestedAt(c.getRequestedAt())
            .hrReviewerId(c.getHrReviewerId())
            .hrReviewedAt(c.getHrReviewedAt())
            .hrReviewNote(c.getHrReviewNote())
            .deciderId(c.getDeciderId())
            .decidedAt(c.getDecidedAt())
            .decisionNote(c.getDecisionNote())
            .reason(c.getReason())
            .status(c.getStatus())
            .stageLabel(c.stageLabel())
            .originalId(c.getOriginalId())
            .beforeIn(c.getBeforeIn())
            .beforeOut(c.getBeforeOut())
            .afterIn(c.getAfterIn())
            .afterOut(c.getAfterOut()).returnTime(c.getReturnTime())
            .build();
    }
}
