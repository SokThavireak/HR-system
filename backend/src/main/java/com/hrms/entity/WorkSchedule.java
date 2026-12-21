package com.hrms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "work_schedules")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WorkSchedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "worksite_id", nullable = false)
    private Worksite worksite;

    @Column(nullable = false)
    private LocalDate startDate;

    @Column(nullable = false)
    private LocalTime startTime;

    @Column(nullable = false)
    private LocalDate endDate;

    @Column(nullable = false)
    private LocalTime endTime;

    @Column(nullable = false, length = 64)
    private String timezone;

    @Column(nullable = false)
    private Instant scheduledStartAt;

    @Column(nullable = false)
    private Instant scheduledEndAt;

    @Column(nullable = false)
    @Builder.Default
    private Integer graceMinutes = 30;
    private Boolean cutoffInclusive;

    @Column(nullable = false)
    @Builder.Default
    private Boolean active = true;

    private Long createdBy;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Column(nullable = false)
    private Instant updatedAt;

    @Version
    private Long version;

    @PrePersist
    protected void onCreate() {
        Instant now = Instant.now();
        if (createdAt == null) createdAt = now;
        if (updatedAt == null) updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = Instant.now();
    }

    public boolean isOvernight() {
        return endDate != null && startDate != null && endDate.isAfter(startDate);
    }

    public Instant overdueCutoffAt() {
        int grace = graceMinutes != null ? graceMinutes : com.hrms.config.AppAttendanceProperties.DEFAULT_GRACE_MINUTES;
        return scheduledEndAt.plusSeconds(grace * 60L);
    }
}
