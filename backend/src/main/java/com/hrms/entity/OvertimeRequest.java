package com.hrms.entity;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;
import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "overtime_requests", uniqueConstraints = @UniqueConstraint(columnNames = {"employee_id", "workday"}))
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
    @Column(length = 500, nullable = false)
    private String reason;
    @Enumerated(EnumType.STRING)
    private Status status = Status.PENDING;
    private Instant submittedAt;
    private Long reviewedBy;
    private Instant reviewedAt;
    @Column(length = 500)
    private String decisionNote;
}
