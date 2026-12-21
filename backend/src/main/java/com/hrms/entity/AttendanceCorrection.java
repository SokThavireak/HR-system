package com.hrms.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.*;

@Entity
@Table(name = "attendance_corrections")
@Getter @Setter
public class AttendanceCorrection {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Version private Long version;
    private Long userId;
    private String employeeId;
    private Long siteId;
    private LocalDate workday;
    private Long requesterId;
    @Column(length = 40)
    private String requesterRole;
    private Long hrReviewerId;
    private Instant hrReviewedAt;
    @Column(length = 255)
    private String hrReviewNote;
    private Long deciderId;
    private Instant requestedAt;
    private Instant decidedAt;
    @Column(length = 255)
    private String decisionNote;
    private String reason;
    private String status;
    @Column(length = 128)
    private String idempotencyKey;
    private Long originalId;
    private Long originalVersion;
    private LocalDateTime beforeIn;
    private LocalDateTime beforeOut;
    private LocalDateTime afterIn;
    private LocalDateTime afterOut;
    private LocalDateTime returnTime;

    public String stageLabel() {
        if (status == null) return "Unknown";
        return switch (status) {
            case "SUBMITTED_TO_HR" -> "Submitted to site HR";
            case "PENDING" -> "Pending Super Admin approval";
            case "APPROVED" -> "Approved";
            case "REJECTED" -> "Rejected";
            default -> status;
        };
    }
}
