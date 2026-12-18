package com.hrms.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.time.LocalDate;

@Entity
@Table(name = "missed_checkout_reminders")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MissedCheckoutReminder {

    public enum DeliveryStatus {
        CLAIMED,
        SENT,
        FAILED,
        DELIVERY_UNKNOWN,
        SUPPRESSED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private Long attendanceId;

    @Column(nullable = false)
    private Long userId;

    private Long worksiteId;
    private Long scheduleId;

    @Column(nullable = false)
    private LocalDate workday;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private DeliveryStatus status;

    @Column(nullable = false)
    @Builder.Default
    private Integer attemptCount = 0;

    @Column(length = 100)
    private String claimedBy;

    private Instant claimedAt;
    private Instant sentAt;
    private Instant lastAttemptAt;
    private Instant nextRetryAt;

    @Column(length = 64)
    private String lastOutcomeCode;

    @Column(length = 255)
    private String lastErrorSummary;

    private Long telegramMessageId;

    @Version
    private Long version;
}
