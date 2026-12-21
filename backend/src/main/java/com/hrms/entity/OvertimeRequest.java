package com.hrms.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "overtime_requests")
@Getter
@Setter
public class OvertimeRequest {
    public enum Status { PENDING, APPROVED, REJECTED }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(optional = false) @JoinColumn(name = "employee_id")
    private User employee;
    @Column(nullable = false)
    private Long worksiteId;
    @Column(nullable = false)
    private LocalDate workday;
    private int minutes;
    private java.math.BigDecimal multiplier;
    private Long attendanceId;
    @Version private Long version;
    @Column(length = 500, nullable = false)
    private String reason;
    @Enumerated(EnumType.STRING)
    private Status status = Status.PENDING;
    private Instant submittedAt;
    private Long reviewedBy;
    private Instant reviewedAt;
    @Column(length = 4000)
    private String periodsJson;
    private Long previousRequestId;
    @Column(nullable = false)
    private int revisionNumber = 1;
    @Column(length = 500)
    private String decisionNote;
}
