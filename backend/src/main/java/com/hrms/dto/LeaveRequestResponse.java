package com.hrms.dto;

import com.hrms.entity.LeaveRequest;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LeaveRequestResponse {
    private Long id;
    private UserSummaryResponse user;
    private LeaveRequest.LeaveType leaveType;
    private LocalDate startDate;
    private LocalDate endDate;
    private Integer totalDays;
    private String reason;
    private LeaveRequest.LeaveStatus status;
    private UserSummaryResponse approvedBy;
    private LocalDateTime approvedAt;
    private String rejectionReason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public static LeaveRequestResponse from(LeaveRequest lr) {
        if (lr == null) {
            return null;
        }
        return LeaveRequestResponse.builder()
            .id(lr.getId())
            .user(UserSummaryResponse.from(lr.getUser()))
            .leaveType(lr.getLeaveType())
            .startDate(lr.getStartDate())
            .endDate(lr.getEndDate())
            .totalDays(lr.getTotalDays())
            .reason(lr.getReason())
            .status(lr.getStatus())
            .approvedBy(UserSummaryResponse.from(lr.getApprovedBy()))
            .approvedAt(lr.getApprovedAt())
            .rejectionReason(lr.getRejectionReason())
            .createdAt(lr.getCreatedAt())
            .updatedAt(lr.getUpdatedAt())
            .build();
    }
}
