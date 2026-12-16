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
    private Long requesterId;
    private Long deciderId;
    private Instant requestedAt;
    private Instant decidedAt;
    private String reason;
    private String status;
    private Long originalId;
    private Long originalVersion;
    private LocalDateTime beforeIn;
    private LocalDateTime beforeOut;
    private LocalDateTime afterIn;
    private LocalDateTime afterOut;
}
