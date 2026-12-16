package com.hrms.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(
    name = "attendance",
    uniqueConstraints = @UniqueConstraint(name = "uk_attendance_user_date", columnNames = {"user_id", "date"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Attendance {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler", "password", "roles"})
    private User user;

    @Column(nullable = false)
    private LocalDate date;

    private LocalDateTime clockInTime;
    private LocalDateTime clockOutTime;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    @Builder.Default
    private AttendanceStatus status = AttendanceStatus.PRESENT;

    private Double hoursWorked;
    private Double overtimeHours;
    private Integer lateMinutes;
    private String clockInNote;
    private String clockOutNote;

    // Immutable check-in/out worksite snapshots (preserved even if user's worksite changes later)
    private Long checkInWorksiteId;
    private String checkInWorksiteName;
    private Double checkInDistanceMeters;
    private Double checkInAccuracyMeters;

    @Column(length = 128)
    private String checkInIdempotencyKey;

    private Long checkOutWorksiteId;
    private String checkOutWorksiteName;
    private Double checkOutDistanceMeters;
    private Double checkOutAccuracyMeters;

    @Column(length = 128)
    private String checkOutIdempotencyKey;

    @Column(length = 32)
    private String source;

    @Version
    private Long version;

    public enum AttendanceStatus {
        PRESENT, ABSENT, LATE, HALF_DAY, ON_LEAVE
    }
}
